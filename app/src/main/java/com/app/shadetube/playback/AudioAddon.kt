package com.app.shadetube.playback

import com.app.shadetube.catalog.Track
import com.app.shadetube.core.Http
import com.app.shadetube.core.AudioSource
import com.app.shadetube.core.AudioQuality
import com.app.shadetube.core.isArray
import kotlinx.serialization.json.JsonElement
import com.app.shadetube.core.arr
import com.app.shadetube.core.bool
import com.app.shadetube.core.get
import com.app.shadetube.core.long
import com.app.shadetube.core.parseJsonOrNull
import com.app.shadetube.core.str
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException
import java.text.Normalizer
import java.util.Locale

/** HTTP audio sources using a manifest, track search, and a direct stream URL. */
internal object AudioAddon {
    private val marks = Regex("\\p{M}+")
    private val punctuation = Regex("[^\\p{L}\\p{N}]+")
    internal val client by lazy {
        Http.client.newBuilder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .dns { host ->
                val addresses = Dns.SYSTEM.lookup(host)
                if (addresses.any { Http.isLocalHost(it.hostAddress.orEmpty(), resolve = false) }) {
                    throw UnknownHostException("The add-on must use a public host.")
                }
                addresses
            }
            .build()
    }

    fun manifestUrl(value: String): HttpUrl? {
        if (value.length > 4096) return null
        val url = publicHttps(value.trim()) ?: return null
        if (url.host == "addons.clashgram.org" || url.fragment != null) return null
        if (url.encodedPath.endsWith(".json", ignoreCase = true)) return url
        return url.newBuilder()
            .encodedPath(url.encodedPath.trimEnd('/') + "/manifest.json")
            .build()
    }

    class AccessRequired : IOException("Access pass required")

    suspend fun add(input: String): AudioSource = withContext(Dispatchers.IO) {
        val url = manifestUrl(input) ?: throw IOException()
        val manifest = validate(url)
        val name = if (Muzo.manifest(url)) "Muzo" else manifest.str("name").trim().take(44)
        val version = manifest.str("version").take(16)
        if (name.contains('/') || version.contains('/') || name.contains("live_", true)) throw IOException()
        AudioSource(AddonSecret.seal(url.toString()), name, version, strictFlac = supportsStrictFlac(manifest))
    }

    internal fun supportsStrictFlac(manifest: JsonElement): Boolean =
        manifest["settings"].arr.any { setting ->
            setting.str("key") == "quality" && setting["options"].arr.any { it.str("value") == "strict" }
        }

    private suspend fun validate(url: HttpUrl): JsonElement {
        val manifest = read(url)
        val resources = manifest["resources"].arr.mapNotNull { (it as? JsonPrimitive)?.content }
        if (manifest.str("id").isBlank() || manifest.str("name").isBlank() ||
            manifest.str("version").isBlank() || "search" !in resources || "stream" !in resources
        ) throw IOException()
        return manifest
    }

    suspend fun test(secret: String) = withContext(Dispatchers.IO) {
        val url = manifestUrl(AddonSecret.open(secret)) ?: throw SourceFailure("Check saved link")
        validate(url)
        if (Muzo.manifest(url)) return@withContext
        if (!read(endpoint(url, "search").addQueryParameter("q", "Rhiannon Fleetwood Mac").build())["tracks"].isArray) throw SourceFailure("Invalid search response")
    }

    const val YOUTUBE = "builtin:youtube"
    const val JIO = "builtin:jiosaavn"
    fun configured(settings: com.app.shadetube.core.Settings) = settings.audioSources
        .filter { it.secret.isNotBlank() && it.secret != JIO && it.secret != YOUTUBE }
        .distinctBy { it.secret }


    fun qualities(source: AudioSource) = if (source.secret == JIO) listOf(AudioQuality.High)
        else listOf(AudioQuality.Lossless, AudioQuality.High)

    fun ordered(settings: com.app.shadetube.core.Settings): List<AudioSource> {
        val rows = configured(settings).toMutableList()
        listOf(
            settings.jioPosition to AudioSource(JIO, "JioSaavn", enabled = settings.jioSaavn, tier = "high"),
            settings.youtubePosition to AudioSource(YOUTUBE, "YouTube", enabled = settings.youtubeEnabled)
        ).sortedBy { it.first }.forEach { (position, source) ->
            rows.add(position.coerceIn(0, rows.size), source)
        }
        return rows
    }

    fun sources(settings: com.app.shadetube.core.Settings, track: Track) =
        ordered(settings).filter { it.secret != YOUTUBE &&
            (it.secret != JIO || it.enabled && track.id.startsWith("spotify:track:")) }


    // Suppress duplicate metadata misses during the same background upgrade window.
    private val saavnMisses = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 64
    }

    private suspend fun saavn(track: Track): DirectStream? {
        if (track.name.isBlank() || track.artistLine.isBlank() || track.durationMs <= 0) return null
        val url = "https://www.jiosaavn.com/api.php".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("__call", "search.getResults")
            .addQueryParameter("_format", "json").addQueryParameter("_marker", "0")
            .addQueryParameter("api_version", "4").addQueryParameter("ctx", "android")
            .addQueryParameter("q", baseTitle(track.name) + " " + track.artists.first().name)
            .addQueryParameter("p", "1").addQueryParameter("n", "10").build()
        val key = track.id + "|" + track.durationMs + "|" + track.name + "|" + track.artistLine
        if ((synchronized(saavnMisses) { saavnMisses[key] } ?: Long.MIN_VALUE) > System.nanoTime()) return null
        val catalog = read(url)
        if (!catalog["results"].isArray) throw SourceFailure("Invalid JioSaavn catalog response")
        val ids = saavnIds(catalog, track)
        val match = if (ids.isEmpty()) null else {
            val details = "https://saavn.sumit.co/api/songs".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("ids", ids.keys.joinToString(",")).build()
            val result = read(details)
            if (!result["data"].isArray) throw SourceFailure("Invalid JioSaavn song response")
            saavnMatch(result, track, ids)
        }
        if (match == null) synchronized(saavnMisses) { saavnMisses[key] = System.nanoTime() + 10_000_000_000L }
        return match
    }

    // Query the catalog once, then resolve only matching IDs in one batch.
    internal fun saavnIds(json: JsonElement, track: Track): Map<String, Boolean> =
        json["results"].arr.take(10).mapNotNull { row ->
            val info = row["more_info"]
            val id = row.str("id")
            if (!id.matches(Regex("[a-zA-Z0-9_-]{8}"))) return@mapNotNull null
            val credits = info["artistMap"]
            val artist = (credits["primary_artists"].arr + credits["featured_artists"].arr)
                .map { it.str("name") }.filter(String::isNotBlank).distinct().joinToString(", ")
            val candidate = com.app.shadetube.core.jsonOf("id" to id,
                "title" to row.str("title").replace("&amp;", "&").replace("&#039;", "'"),
                "artist" to artist.replace("&amp;", "&"), "duration" to info.long("duration"))
            if (bestId(listOf(candidate), track) == null) null else id to info.bool("320kbps")
        }.sortedByDescending { it.second }.distinctBy { it.first }.take(3).toMap()

    internal fun saavnMatch(json: JsonElement, track: Track, ids: Map<String, Boolean>? = null): DirectStream? {
        val rows = if (ids != null) json["data"].arr.filter { it.str("id") in ids }.take(3)
            else json["data"]["results"].arr.ifEmpty { json["results"].arr }.take(8)
        val candidates = rows.mapIndexed { i, row ->
            val artist = (row["artists"]["primary"].arr + row["artists"]["featured"].arr)
                .map { it.str("name") }.filter(String::isNotBlank).distinct().joinToString(", ")
                .ifBlank { listOf(row.str("primaryArtists"), row.str("featuredArtists")).filter(String::isNotBlank).joinToString(", ") }
            com.app.shadetube.core.jsonOf("id" to i.toString(), "title" to row.str("name").replace("&amp;", "&"),
                "artist" to artist, "duration" to row.long("duration"))
        }
        // A single release can be missing audio or carry only the lower rendition.
        // Rank playable rows within each tier without issuing another search.
        for (tier in listOf("320kbps", "160kbps")) {
            val playable = rows.mapIndexedNotNull { index, row ->
                if (tier == "320kbps" && ids?.get(row.str("id")) == false) return@mapIndexedNotNull null
                val url = row["downloadUrl"].arr.firstNotNullOfOrNull { link ->
                    if (link.str("quality").replace(" ", "").lowercase() != tier) return@firstNotNullOfOrNull null
                    publicHttps(link.str("url").ifBlank { link.str("link") })
                        ?.takeIf { it.host == "aac.saavncdn.com" && it.port == 443 }
                } ?: return@mapIndexedNotNull null
                index to url
            }.toMap()
            val id = bestId(playable.keys.map { candidates[it] }, track)?.toIntOrNull() ?: continue
            return DirectStream(playable.getValue(id).toString())
        }
        return null
    }

    data class Hit(val audio: DirectStream, val provider: AudioSource, val tier: String)

    // Only spend background time on a higher tier. Never trust a quality label alone.
    suspend fun upgrade(sources: List<AudioSource>, track: Track, quality: AudioQuality, base: String,
                        report: (String) -> Unit = {},
                        fetch: suspend (AudioSource, String) -> DirectStream? = { source, tier ->
                            val mode = if (tier == "lossless" && source.strictFlac) "strict" else tier
                            resolveWithReason(source.secret, track, mode) { report(source.name + ": " + it) }
                                ?.takeIf {
                                    val ok = probe(it.url, tier)
                                    if (!ok) report(source.name + ": Audio header check failed")
                                    ok
                                }
                        }): Hit? {
        val tiers = buildList {
            if (quality == AudioQuality.Lossless) add("lossless")
            if (quality != AudioQuality.Normal && base == "normal") add("high")
        }
        for (tier in tiers) for (source in sources) {
            if (!source.enabled || source.secret.isBlank() || cooling(source.secret)) continue
            if (tier == "lossless" && (source.secret == JIO || source.tier == "high")) continue
            if (tier != "lossless" && source.isMuzo) continue
            if (tier == "high" && source.strictFlac && source.tier != "high") continue
            val resolved = withTimeoutOrNull(if (source.isMuzo) 5000L else 3100L) { Result.success(fetch(source, tier)) }
            if (resolved == null) report(source.name + ": Upgrade timed out")
            val candidate = resolved?.getOrNull() ?: continue
            return Hit(candidate, source, tier)
        }
        return null
    }

    internal fun validHeader(bytes: ByteArray, tier: String): Boolean {
        if (bytes.size < 42) return false
        fun u(i: Int) = bytes[i].toInt() and 255
        if (tier == "high") {
            // ADTS or an ISO audio container. The decoder reports the actual codec.
            return (u(0) == 255 && u(1) and 0xf6 == 0xf0) ||
                (bytes.decodeToString(4, 8) == "ftyp" &&
                    bytes.decodeToString(8, 12) in listOf("M4A ", "isom", "mp42", "mp41"))
        }
        val rate = (u(18) shl 12) or (u(19) shl 4) or (u(20) shr 4)
        val channels = ((u(20) shr 1) and 7) + 1
        return rate in 8000..384000 && StreamFacts.inspect("audio/flac", rate, channels, 0, bytes).badge != null
    }

    private suspend fun probe(value: String, tier: String): Boolean {
        val url = publicHttps(value) ?: return false
        return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val call = client.newCall(okhttp3.Request.Builder().url(url).header("Range", "bytes=0-41").build())
            call.timeout().timeout(1400, TimeUnit.MILLISECONDS)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) = cont.resumeWith(Result.success(false))
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val ok = runCatching {
                        response.use { (it.code == 206 || it.code == 200) && validHeader(it.body.source().readByteArray(42L), tier) }
                    }.getOrDefault(false)
                    cont.resumeWith(Result.success(ok))
                }
            })
        }
    }

    private var cache: android.content.SharedPreferences? = null
    fun initCache(context: android.content.Context) {
        cache = context.getSharedPreferences("addon_matches", 0)
    }

    private fun key(value: String) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    private val failures = object : LinkedHashMap<String, Pair<Int, Long>>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Int, Long>>?) = size > 32
    }

    private fun cooling(secret: String) = synchronized(failures) {
        (failures[key(secret)]?.second ?: 0L) > System.currentTimeMillis()
    }

    private fun record(secret: String, success: Boolean) {
        // The shared Saavn endpoint already has a host-level Retry-After deadline.
        if (secret == JIO) return
        val k = key(secret)
        synchronized(failures) {
            val count = (failures[k]?.first ?: 0) + 1
            if (success) failures.remove(k)
            else failures[k] = if (count >= 3) 0 to (System.currentTimeMillis() + 30000) else count to 0L
        }
    }

    suspend fun warm(sources: List<AudioSource>, track: Track) {
        if (cache == null) return
        val source = sources.firstOrNull { it.enabled && !it.isMuzo && it.secret != JIO && !cooling(it.secret) } ?: return
        try {
            withTimeoutOrNull(2000) {
                val manifest = manifestUrl(AddonSecret.open(source.secret)) ?: return@withTimeoutOrNull
                if (manifest.host != Muzo.HOST) cachedMatch(manifest, track)
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { /* speculative */ }
    }

    private fun matchKey(manifest: HttpUrl, track: Track) =
        key(manifest.toString() + "|" + track.id + "|" + track.name + "|" + track.artistLine + "|" + track.durationMs)

    private suspend fun cachedMatch(manifest: HttpUrl, track: Track): String? {
        val prefs = cache ?: return findMatch(manifest, track)
        val k = matchKey(manifest, track)
        val value = prefs.getString(k, null)
        if (value != null && (value.substringBefore(':').toLongOrNull() ?: 0L) > System.currentTimeMillis())
            return value.substringAfter(':')
        val id = findMatch(manifest, track) ?: return null
        if (id.length <= 160 && !id.contains("://")) {
            synchronized(prefs) {
                val all = prefs.all
                val editor = prefs.edit()
                if (all.size >= 256) all.entries.sortedBy { it.value.toString() }.take(32).forEach { editor.remove(it.key) }
                editor.putString(k, (System.currentTimeMillis() + 86400000L).toString() + ":" + id).apply()
            }
        }
        return id
    }

    suspend fun quick(sources: List<AudioSource>, track: Track, quality: AudioQuality,
                      report: (String) -> Unit,
                      lookup: (suspend (String, Track, String) -> DirectStream?)? = null): Hit? = kotlinx.coroutines.coroutineScope {
        val available = sources.filter {
            if (it.enabled && cooling(it.secret)) {
                report(it.name + ": Temporarily cooling down")
                false
            } else it.enabled
        }
        if (available.firstOrNull()?.secret == JIO) {
            first(available.take(1), track, AudioQuality.High, report = report, lookup = lookup)?.let { return@coroutineScope it }
            return@coroutineScope first(available.drop(1), track, quality, report = report, lookup = lookup)
        }
        val (aac, addons) = available.partition { it.secret == JIO }
        val backup = async { first(aac, track, AudioQuality.High, report = report, lookup = lookup) }
        val primary = async { first(addons, track, quality, report = report, lookup = lookup) }
        try {
            // Prefer FLAC briefly. A timeout here must not cancel a still-useful lookup.
            val early = withTimeoutOrNull(1050L) { primary.await() }
            if (early != null && early.tier != "normal") return@coroutineScope early
            kotlinx.coroutines.selects.select<Hit?> {
                primary.onAwait { hit ->
                    if (hit == null || hit.tier == "normal") backup.await() ?: hit else hit
                }
                backup.onAwait { hit -> hit ?: primary.await() }
            }
        } finally {
            primary.cancel()
            backup.cancel()
        }
    }

    suspend fun first(sources: List<AudioSource>, track: Track, quality: AudioQuality,
                      preferred: String? = null,
        report: (String) -> Unit = {},
        lookup: (suspend (String, Track, String) -> DirectStream?)? = null): Hit? {
        val active = sources.filter { it.enabled && it.secret.isNotBlank() && (preferred == null || preferred == it.secret) }.distinctBy { it.secret }
        if (active.isEmpty()) return null
        // Only retain the match within this resolution. Never cache credentials or stream URLs globally.
        val matches = mutableMapOf<String, String?>()
        return withTimeoutOrNull(3600L) {
            val tiers = when (quality) {
                AudioQuality.Lossless -> listOf("lossless", "high", "normal")
                AudioQuality.High -> listOf("high", "normal")
                AudioQuality.Normal -> listOf("normal")
            }
            val timedOut = mutableSetOf<String>()
            for (tier in tiers) for (source in active) {
                if (source.secret in timedOut) continue
                if (source.isMuzo && tier != "lossless") continue
                if (source.secret == JIO && tier != "high") continue
                if (preferred == null && source.tier == "high" && tier == "lossless") continue
                // A FLAC-only source can otherwise silently substitute a lossy mirror
                // or consume the time reserved for the AAC fallback.
                if (source.strictFlac && tier != "lossless" &&
                    (preferred != null || source.tier != "high")) continue
                val requestTier = if (source.strictFlac && tier == "lossless") "strict" else tier
                // Reserve time for the built-in AAC fallback if the preferred source stalls.
                val budget = if (source.secret == JIO) 3200L else (3400L / active.size).coerceAtLeast(1500L)
                val stream = try {
                    val response = withTimeoutOrNull(budget) {
                        Result.success(if (lookup != null) lookup(source.secret, track, requestTier)
                            else resolveWithReason(source.secret, track, requestTier, matches) { report(source.name + ": " + it) })
                    }
                    if (response == null) {
                        timedOut.add(source.secret)
                        report(source.name + ": Timed out")
                        if (lookup == null) record(source.secret, false)
                    }
                    response?.getOrNull()
                } catch (e: CancellationException) { throw e }
                catch (_: IOException) { timedOut.add(source.secret); null }
                if (stream != null) return@withTimeoutOrNull Hit(stream, source, tier)
            }
            null
        }
    }

    suspend fun resolve(secret: String, track: Track, tier: String = "lossless"): DirectStream? =
        resolveWithReason(secret, track, tier) {}

    suspend fun resolveWithReason(secret: String, track: Track, tier: String,
        matches: MutableMap<String, String?> = mutableMapOf(), report: (String) -> Unit): DirectStream? {
        try {
            return withContext(Dispatchers.IO) { if (secret == JIO) saavn(track) else search(secret, track, tier, matches) }
                .also { record(secret, true); if (it == null) report("No confident playable match") }
        } catch (e: SourceFailure) {
            record(secret, false)
            report(e.summary)
            return null
        } catch (_: AccessRequired) {
            report("Source denied access")
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            record(secret, false)
            report("Source unavailable")
            return null
        }
    }

    private val separators = Regex("""(?i)\s*(?:[,;&]|\s+(?:feat\.?|ft\.?|featuring|and|with)\s+)\s*""")
    private fun credits(value: String) = value.split(separators).map(::normalized).filter(String::isNotEmpty)

    // Treat a featured credit in the title as an artist only when explicitly marked.
    // Keep edition labels (live, acoustic, remix, etc.) in the title.
    private val feature = Regex("""(?i)\s*[\(\[](?:feat\.?|ft\.?|featuring)\s+([^()\[\]]+)[)\]]\s*$""")
    private fun baseTitle(value: String) = value.replace(feature, "").trim()
    private fun allCredits(title: String, artist: String): List<String> {
        val featured = feature.find(title)?.groupValues?.get(1).orEmpty()
        return (credits(artist) + credits(featured)).distinct()
    }

    internal fun bestId(tracks: List<JsonElement>, track: Track): String? {
        val title = normalized(baseTitle(track.name))
        val artists = allCredits(track.name, track.artistLine)
        if (title.isEmpty() || artists.isEmpty() || track.durationMs <= 0) return null
        val tolerance = (track.durationMs / 50).coerceIn(1500, 4000)
        return tracks.take(100).mapNotNull {
            val id = it.str("id")
            val length = it.long("duration")
            if (id.isBlank() || id.length > 512 || id == "." || id == ".." || length !in 1L..2147483L) return@mapNotNull null
            val delta = kotlin.math.abs((if (length >= 10000L) length else length * 1000L) - track.durationMs)
            if (delta > tolerance || normalized(baseTitle(it.str("title"))) != title) return@mapNotNull null
            val candidate = allCredits(it.str("title"), it.str("artist"))
            if (candidate.firstOrNull() != artists.first() || candidate.drop(1).sorted() != artists.drop(1).sorted()) return@mapNotNull null
            val exact = normalized(track.artistLine) == normalized(it.str("artist"))
            id to (delta + if (exact) 0 else 500)
        }.minByOrNull { it.second }?.first
    }

    private suspend fun findMatch(manifest: HttpUrl, track: Track): String? {
        if (track.name.isBlank() || track.artistLine.isBlank() || track.durationMs <= 0) return null
        if (Muzo.manifest(manifest)) {
            if (track.videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) return track.videoId
            Muzo.checkBudget(manifest, search = true)
        }
        val query = endpoint(manifest, "search")
            .addQueryParameter("q", "${track.name} ${track.artistLine}").build()
        val response = read(query)
        val tracks = if (Muzo.manifest(manifest)) Muzo.tracks(response) else response["tracks"].arr
        val id = bestId(tracks, track) ?: run {
            if (Muzo.manifest(manifest)) throw SourceFailure(if (tracks.isEmpty()) "No search results" else "No confident track match")
            val first = track.artists.firstOrNull()?.name ?: return null
            if (manifest.host == Muzo.HOST) return null
            if (first == track.artistLine && baseTitle(track.name) == track.name) return null
            val simpler = endpoint(manifest, "search").addQueryParameter("q", "${baseTitle(track.name)} $first").build()
            val retry = read(simpler)
            bestId(retry["tracks"].arr, track) ?: return null
        }
        return id
    }

    private suspend fun search(secret: String, track: Track, tier: String, matches: MutableMap<String, String?>): DirectStream? {
        val manifest = manifestUrl(AddonSecret.open(secret)) ?: return null
        if (Muzo.manifest(manifest)) {
            if (tier != "lossless" && tier != "strict") return null
            return Muzo.lookup(manifest, matchKey(manifest, track)) {
                streamFor(manifest, track, tier, secret, matches)
            }
        }
        return streamFor(manifest, track, tier, secret, matches)
    }

    private suspend fun streamFor(manifest: HttpUrl, track: Track, tier: String, secret: String,
                                  matches: MutableMap<String, String?>): DirectStream? {
        if (!matches.containsKey(secret)) matches[secret] = cachedMatch(manifest, track)
        val id = matches[secret] ?: return null
        Muzo.checkBudget(manifest, search = false)
        val stream = endpoint(manifest, "stream").addPathSegment(id)
            .addQueryParameter("quality", tier).build()
        val result = try { read(stream) } catch (e: SourceFailure) {
            if (e.summary == "Server HTTP 404") cache?.edit()?.remove(matchKey(manifest, track))?.apply()
            throw e
        }
        if (Muzo.manifest(manifest)) {
            if (result.bool("encrypted")) throw SourceFailure("Unsupported encrypted stream")
            val raw = result.str("url").ifBlank { result.str("streamUrl") }.ifBlank { result["data"].str("url") }
            val link = publicHttps(raw) ?: throw SourceFailure("No playable stream URL")
            return DirectStream(link.toString())
        }
        if (result.bool("encrypted")) return null
        val url = publicHttps(result.str("url", result.str("streamUrl"))) ?: return null
        return DirectStream(url.toString())
    }

    private fun endpoint(manifest: HttpUrl, path: String) = manifest.newBuilder()
        .encodedPath(manifest.encodedPath.substringBeforeLast('/') + "/" + path)

    // Only local, fixed descriptions may reach the UI. Never use a URL or an exception message.
    open class SourceFailure(val summary: String) : IOException()
    private class Retryable(summary: String) : SourceFailure(summary)

    private suspend fun read(url: HttpUrl): JsonElement = try {
        request(url)
    } catch (_: Retryable) {
        if (url.host == Muzo.HOST) throw SourceFailure("Muzo unavailable")
        kotlinx.coroutines.delay(120)
        request(url)
    }

    // Keep rate limiting host-scoped. Never cache signed URLs, credentials or response bodies.
    private val paused = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 32
    }

    private suspend fun request(url: HttpUrl): JsonElement = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val until = synchronized(paused) { paused[url.host] }
        if (until != null && until > System.nanoTime()) {
            cont.resumeWith(Result.failure(SourceFailure("Rate limited. Retry in ${((until - System.nanoTime()) / 1_000_000_000L).coerceAtLeast(0) + 1}s")))
            return@suspendCancellableCoroutine
        }
        val call = client.newCall(okhttp3.Request.Builder().url(url).build())
        call.timeout().timeout(if (url.host == Muzo.HOST) 5200L else 3300L, TimeUnit.MILLISECONDS)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                val failure = when (e) {
                    is UnknownHostException -> SourceFailure("Host unavailable")
                    is javax.net.ssl.SSLException -> SourceFailure("Secure connection failed")
                    is java.io.InterruptedIOException -> SourceFailure("Source timed out")
                    else -> Retryable("Connection failed")
                }
                cont.resumeWith(Result.failure(failure))
            }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                cont.resumeWith(runCatching {
                    response.use {
                        if (url.host == Muzo.HOST) Muzo.record(url, DailyCredits.parse(null,
                            it.header("X-RateLimit-Limit"), it.header("X-RateLimit-Remaining"), System.currentTimeMillis() / 86400000L))
                        if (it.code == 429) {
                            val seconds = (it.header("Retry-After")?.toLongOrNull() ?: 30L).coerceIn(1, 600)
                            synchronized(paused) { paused[url.host] = System.nanoTime() + seconds * 1_000_000_000L }
                            throw SourceFailure("Rate limited. Retry in ${seconds}s")
                        }
                        if (it.code == 401 || it.code == 403) throw AccessRequired()
                        if (it.code in 502..504 && it.header("Retry-After") == null) throw Retryable("Server HTTP ${it.code}")
                        if (!it.isSuccessful) throw SourceFailure("Server HTTP ${it.code}")
                        val source = it.body.source()
                        if (source.request(262145L)) throw SourceFailure("Response too large")
                        parseJsonOrNull(source.readUtf8()) ?: throw SourceFailure("Invalid source response")
                    }
                })
            }
        })
    }

    private fun publicHttps(value: String): HttpUrl? = value.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty() &&
            !Http.isLocalHost(it.host, resolve = false)
    }

    private fun normalized(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKD)
            .replace(marks, "")
            .lowercase(Locale.ROOT)
            .replace(punctuation, " ")
            .trim()
}
