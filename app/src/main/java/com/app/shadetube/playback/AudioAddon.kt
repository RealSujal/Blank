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
        if (url.fragment != null) return null
        if (url.encodedPath.endsWith(".json", ignoreCase = true)) return url
        return url.newBuilder()
            .encodedPath(url.encodedPath.trimEnd('/') + "/manifest.json")
            .build()
    }

    class AccessRequired : IOException("Access pass required")

    suspend fun add(input: String): AudioSource = withContext(Dispatchers.IO) {
        val url = manifestUrl(input) ?: throw IOException()
        val manifest = validate(url)
        val name = manifest.str("name").trim().take(44)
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
        if (!read(endpoint(url, "search").addQueryParameter("q", "Rhiannon Fleetwood Mac").build())["tracks"].isArray) throw SourceFailure("Invalid search response")
    }

    const val JIO = "builtin:jiosaavn"
    fun configured(settings: com.app.shadetube.core.Settings) = settings.audioSources
        .filter { it.secret.isNotBlank() && it.secret != JIO }
        .distinctBy { it.secret }
        .sortedByDescending { it.isMuzo }

    fun qualities(source: AudioSource) = if (source.secret == JIO) listOf(AudioQuality.High)
        else listOf(AudioQuality.Lossless, AudioQuality.High)

    fun sources(settings: com.app.shadetube.core.Settings, track: Track): List<AudioSource> {
        val configured = configured(settings)
        return if (settings.jioSaavn && track.id.startsWith("spotify:track:"))
            configured + AudioSource(JIO, "JioSaavn", tier = "high") else configured
    }

    private suspend fun saavn(track: Track): DirectStream? {
        if (track.name.isBlank() || track.artistLine.isBlank() || track.durationMs <= 0) return null
        val url = "https://saavn.sumit.co/api/search/songs".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("query", track.name + " " + track.artists.first().name)
            .addQueryParameter("limit", "8").build()
        return saavnMatch(request(url), track)
    }

    internal fun saavnMatch(json: JsonElement, track: Track): DirectStream? {
        val rows = json["data"]["results"].arr.take(8)
        val candidates = rows.mapIndexed { i, row ->
            val artist = row["artists"]["primary"].arr.joinToString(", ") { it.str("name") }
            com.app.shadetube.core.jsonOf("id" to i.toString(), "title" to row.str("name").replace("&amp;", "&"),
                "artist" to artist, "duration" to row.long("duration"))
        }
        val i = bestId(candidates, track)?.toIntOrNull() ?: return null
        val links = rows[i]["downloadUrl"].arr
        for (tier in listOf("320kbps", "160kbps")) {
            val raw = links.firstOrNull { it.str("quality") == tier }?.str("url") ?: continue
            val url = publicHttps(raw) ?: continue
            if (url.host == "aac.saavncdn.com" && url.port == 443) return DirectStream(url.toString())
        }
        return null
    }

    data class Hit(val audio: DirectStream, val provider: AudioSource, val tier: String)

    // Only spend background time on a higher tier. Never trust a quality label alone.
    suspend fun upgrade(sources: List<AudioSource>, track: Track, quality: AudioQuality, base: String,
                        fetch: suspend (AudioSource, String) -> DirectStream? = { source, tier ->
                            val mode = if (tier == "lossless" && source.strictFlac) "strict" else tier
                            resolve(source.secret, track, mode)?.takeIf { probe(it.url, tier) }
                        }): Hit? {
        val tiers = buildList {
            if (quality == AudioQuality.Lossless) add("lossless")
            if (quality != AudioQuality.Normal && base == "normal") add("high")
        }
        for (tier in tiers) for (source in sources) {
            if (!source.enabled || source.secret.isBlank()) continue
            if (tier == "lossless" && (source.secret == JIO || source.tier == "high")) continue
            if (tier == "high" && source.strictFlac && source.tier != "high") continue
            val candidate = withTimeoutOrNull(3100L) { fetch(source, tier) } ?: continue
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
                        response.use { it.code == 206 && validHeader(it.body.source().readByteArray(42L), tier) }
                    }.getOrDefault(false)
                    cont.resumeWith(Result.success(ok))
                }
            })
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
                if (source.secret == JIO && tier != "high") continue
                if (preferred == null && source.tier == "high" && tier == "lossless") continue
                // A FLAC-only source can otherwise silently substitute a lossy mirror
                // or consume the time reserved for the AAC fallback.
                if (source.strictFlac && quality == AudioQuality.Lossless && tier != "lossless" &&
                    (preferred != null || source.tier != "high")) continue
                val requestTier = if (source.strictFlac && tier == "lossless") "strict" else tier
                // Reserve time for the built-in AAC fallback if the preferred source stalls.
                val budget = (3400L / active.size).coerceAtLeast(900L)
                val stream = try {
                    val response = withTimeoutOrNull(budget) {
                        Result.success(if (lookup != null) lookup(source.secret, track, requestTier)
                            else resolveWithReason(source.secret, track, requestTier, matches, report))
                    }
                    if (response == null) timedOut.add(source.secret)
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
                .also { if (it == null) report("No confident playable match") }
        } catch (e: SourceFailure) {
            report(e.summary)
            return null
        } catch (_: AccessRequired) {
            report("Source denied access")
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            report("Source unavailable")
            return null
        }
    }

    private val separators = Regex("""(?i)\s*(?:[,;&]|\s+(?:feat\.?|ft\.?|featuring|and|with)\s+)\s*""")
    private fun credits(value: String) = value.split(separators).map(::normalized).filter(String::isNotEmpty)

    internal fun bestId(tracks: List<JsonElement>, track: Track): String? {
        val title = normalized(track.name)
        val artists = credits(track.artistLine)
        if (title.isEmpty() || artists.isEmpty() || track.durationMs <= 0) return null
        val tolerance = (track.durationMs / 50).coerceIn(1500, 4000)
        return tracks.take(100).mapNotNull {
            val id = it.str("id")
            val length = it.long("duration")
            if (id.isBlank() || id.length > 512 || id == "." || id == ".." || length !in 1L..2147483L) return@mapNotNull null
            val delta = kotlin.math.abs(length * 1000L - track.durationMs)
            if (delta > tolerance || normalized(it.str("title")) != title) return@mapNotNull null
            val candidate = credits(it.str("artist"))
            if (candidate.firstOrNull() != artists.first() || candidate.drop(1).sorted() != artists.drop(1).sorted()) return@mapNotNull null
            val exact = normalized(track.artistLine) == normalized(it.str("artist"))
            id to (delta + if (exact) 0 else 500)
        }.minByOrNull { it.second }?.first
    }

    private suspend fun findMatch(manifest: HttpUrl, track: Track): String? {
        if (track.name.isBlank() || track.artistLine.isBlank() || track.durationMs <= 0) return null
        val query = endpoint(manifest, "search")
            .addQueryParameter("q", "${track.name} ${track.artistLine}").build()
        val id = bestId(read(query)["tracks"].arr, track) ?: run {
            val first = track.artists.firstOrNull()?.name ?: return null
            if (first == track.artistLine) return null
            val simpler = endpoint(manifest, "search").addQueryParameter("q", "${track.name} $first").build()
            bestId(read(simpler)["tracks"].arr, track) ?: return null
        }
        return id
    }

    private suspend fun search(secret: String, track: Track, tier: String, matches: MutableMap<String, String?>): DirectStream? {
        val manifest = manifestUrl(AddonSecret.open(secret)) ?: return null
        if (!matches.containsKey(secret)) matches[secret] = findMatch(manifest, track)
        val id = matches[secret] ?: return null
        val stream = endpoint(manifest, "stream").addPathSegment(id)
            .addQueryParameter("quality", tier).build()
        val result = read(stream)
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
            cont.resumeWith(Result.failure(SourceFailure("Rate limited. Try again later.")))
            return@suspendCancellableCoroutine
        }
        val call = client.newCall(okhttp3.Request.Builder().url(url).build())
        call.timeout().timeout(3300, TimeUnit.MILLISECONDS)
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
                        if (it.code == 429) {
                            val seconds = (it.header("Retry-After")?.toLongOrNull() ?: 30L).coerceIn(1, 600)
                            synchronized(paused) { paused[url.host] = System.nanoTime() + seconds * 1_000_000_000L }
                            throw SourceFailure("Rate limited. Try again later.")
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
