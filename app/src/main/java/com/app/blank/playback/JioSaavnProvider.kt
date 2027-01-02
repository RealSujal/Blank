package com.app.blank.playback

import android.util.Base64
import com.app.blank.catalog.Track
import com.app.blank.core.isArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import com.app.blank.core.arr
import com.app.blank.core.bool
import com.app.blank.core.get
import com.app.blank.core.long
import com.app.blank.core.parseJsonOrNull
import com.app.blank.core.str
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import com.app.blank.playback.AudioAddon.publicHttps
import com.app.blank.playback.AudioAddon.SourceFailure
import com.app.blank.playback.AudioAddon.bestId
import com.app.blank.playback.AudioAddon.baseTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Direct JioSaavn streaming, following BitChord's JioSaavnService
 * (https://github.com/TeamBitChord/BitChord — GPLv3).
 *
 * Blank talks straight to https://www.jiosaavn.com/api.php:
 *   1. search.getResults — find catalogue rows for "artist title"
 *   2. bestId            — keep rows matching title + artist + duration
 *   3. song.getDetails   — fetch the encrypted_media_url for the best id
 *   4. decrypt (DES)     — unwrap the CDN URL, upgrade _96 -> _320 when
 *                          the catalogue says a 320 kbps rendition exists
 *
 * No third-party wrapper (saavn.sumit.co) is involved any more.
 */
internal object JioSaavnProvider {
    // Suppress duplicate metadata misses during the same background upgrade window.
    private val saavnMisses = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 64
    }

    private val API = "https://www.jiosaavn.com/api.php".toHttpUrlOrNull()!!

    suspend fun resolve(track: Track): DirectStream? {
        if (track.name.isBlank() || track.artistLine.isBlank() || track.durationMs <= 0)
            throw SourceFailure("Track has no title, artist or duration")
        val key = track.name + "|" + track.artistLine + "|" + track.durationMs
        synchronized(saavnMisses) {
            val until = saavnMisses[key]
            if (until != null && until > System.nanoTime())
                throw SourceFailure("Recent unsuccessful match cached for 10 seconds")
        }
        val query = (track.artistLine + " " + baseTitle(track.name)).trim()
        val catalog = fetch(searchUrl(query))
        if (!catalog["results"].isArray) throw SourceFailure("Invalid JioSaavn catalog response")
        val ids = saavnIds(catalog, track)
        var match: DirectStream? = null
        for (id in ids.keys) {
            val details = fetch(detailsUrl(id))
            val song = songOf(details) ?: continue
            val info = song["more_info"]
            val url = bestStream(decryptUrl(info.str("encrypted_media_url")), info.bool("320kbps")) ?: continue
            val link = publicHttps(url) ?: continue
            if (link.host != "aac.saavncdn.com" || link.port != 443) continue
            match = DirectStream(url)
            break
        }
        if (match == null) synchronized(saavnMisses) {
            saavnMisses[key] = System.nanoTime() + 10_000_000_000L
        }
        return match ?: throw SourceFailure(when {
            catalog["results"].arr.isEmpty() -> "Catalog returned no results"
            ids.isEmpty() -> "Catalog title, artist or duration mismatch"
            else -> "Song details had no matching playable rendition"
        })
    }

    private fun searchUrl(query: String): HttpUrl = API.newBuilder()
        .addQueryParameter("__call", "search.getResults")
        .addQueryParameter("_format", "json")
        .addQueryParameter("_marker", "0")
        .addQueryParameter("api_version", "4")
        .addQueryParameter("ctx", "android")
        .addQueryParameter("q", query)
        .addQueryParameter("p", "1")
        .addQueryParameter("n", "10")
        .build()

    private fun detailsUrl(id: String): HttpUrl = API.newBuilder()
        .addQueryParameter("__call", "song.getDetails")
        .addQueryParameter("_format", "json")
        .addQueryParameter("_marker", "0")
        .addQueryParameter("api_version", "4")
        .addQueryParameter("ctx", "android")
        .addQueryParameter("pids", id)
        .build()

    /** song.getDetails answers with {"songs":[...]} or a map keyed by id — accept both. */
    private fun songOf(json: JsonElement): JsonElement? {
        val songs = json["songs"]
        if (songs.isArray) return songs.arr.firstOrNull()
        return (json as? JsonObject)?.values?.firstOrNull { it is JsonObject }
    }

    private suspend fun fetch(url: HttpUrl): JsonElement = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36")
            .header("X-Forwarded-For", "49.36.0.1")
            .header("X-Real-IP", "49.36.0.1")
            .header("Accept-Language", "en-IN,en;q=0.9")
            .header("Cookie", "explicit_content=1")
            .build()
        val call = AudioAddon.client.newCall(request)
        call.timeout().timeout(3300, TimeUnit.MILLISECONDS)
        try {
            val response = call.execute()
            response.use {
                if (!it.isSuccessful) throw SourceFailure("Server HTTP ${it.code}")
                parseJsonOrNull(it.body.source().readUtf8())
                    ?: throw SourceFailure("Invalid source response")
            }
        } catch (e: SourceFailure) {
            throw e
        } catch (_: Exception) {
            throw SourceFailure("Connection failed")
        }
    }

    /** JioSaavn hides CDN URLs behind DES + Base64 (key "38346591"). */
    private fun decryptUrl(encryptedUrl: String): String {
        if (encryptedUrl.isBlank()) return ""
        return try {
            val key = SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES")
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, key)
            String(cipher.doFinal(Base64.decode(encryptedUrl, Base64.DEFAULT)), Charsets.UTF_8).trim()
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * Upgrade the CDN URL to the 320 kbps rendition — but only when the
     * catalogue says one exists. Rewriting unconditionally just asks the
     * CDN for a file that isn't there.
     */
    private fun bestStream(decryptedUrl: String, supports320: Boolean): String? {
        if (decryptedUrl.isBlank()) return null
        val rendition = Regex("_(48|96|160|320)\\.(mp4|aac|mp3)(?=[?#]|$)", RegexOption.IGNORE_CASE)
            .find(decryptedUrl) ?: return decryptedUrl
        if (!supports320) return decryptedUrl
        return decryptedUrl.replaceRange(rendition.range, "_320." + rendition.groupValues[2])
    }

    private fun clean(value: String) = value.replace("&amp;", "&")
        .replace("&#039;", "'").replace("&#39;", "'").replace("&quot;", "\"")
        .replace("&nbsp;", " ").replace("’", "'")

    // Query the catalog once, then resolve only matching IDs in one batch.
    internal fun saavnIds(json: JsonElement, track: Track): Map<String, Boolean> = json["results"].arr.take(10).mapNotNull { row ->
        val info = row["more_info"]
        val id = row.str("id")
        if (!id.matches(Regex("[a-zA-Z0-9_-]{8}"))) return@mapNotNull null
        val credits = info["artistMap"]
        val artist = (credits["primary_artists"].arr + credits["featured_artists"].arr)
            .map { it.str("name") }.filter(String::isNotBlank).distinct().joinToString(", ")
            .ifBlank { info.str("primary_artists") }
        val candidate = com.app.blank.core.jsonOf("id" to id, "title" to clean(row.str("title")), "artist" to clean(artist), "duration" to info.long("duration"))
        if (bestId(listOf(candidate), track) == null) null else id to info.bool("320kbps")
    }.sortedByDescending { it.second }.distinctBy { it.first }.take(3).toMap()

    /**
     * Kept for compatibility with older tests — resolve() no longer uses it.
     * It parsed the old saavn.sumit.co wrapper response shape.
     */
    internal fun saavnMatch(json: JsonElement, track: Track, ids: Map<String, Boolean>? = null): DirectStream? {
        val rows = if (ids != null) json["data"].arr.filter { it.str("id") in ids }.take(3) else json["data"]["results"].arr.ifEmpty { json["results"].arr }.take(8)
        val candidates = rows.mapIndexed { i, row ->
            val artist = (row["artists"]["primary"].arr + row["artists"]["featured"].arr)
                .map { it.str("name") }.filter(String::isNotBlank).distinct().joinToString(", ")
                .ifBlank { listOf(row.str("primaryArtists"), row.str("featuredArtists")).filter(String::isNotBlank).joinToString(", ") }
            com.app.blank.core.jsonOf("id" to i.toString(), "title" to clean(row.str("name")), "artist" to clean(artist), "duration" to row.long("duration"))
        }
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
}
