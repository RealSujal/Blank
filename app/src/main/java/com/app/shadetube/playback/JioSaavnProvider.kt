package com.app.shadetube.playback
import com.app.shadetube.catalog.Track
import com.app.shadetube.core.Http
import com.app.shadetube.core.isArray
import kotlinx.serialization.json.JsonElement
import com.app.shadetube.core.arr
import com.app.shadetube.core.bool
import com.app.shadetube.core.get
import com.app.shadetube.core.long
import com.app.shadetube.core.str
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.app.shadetube.playback.AudioAddon.read
import com.app.shadetube.playback.AudioAddon.publicHttps
import com.app.shadetube.playback.AudioAddon.SourceFailure
import com.app.shadetube.playback.AudioAddon.bestId
import com.app.shadetube.playback.AudioAddon.baseTitle

internal object JioSaavnProvider {
    // Suppress duplicate metadata misses during the same background upgrade window.
    private val saavnMisses = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 64
    }

    suspend fun resolve(track: Track): DirectStream? {
        if (track.name.isBlank() || track.artistLine.isBlank() || track.durationMs <= 0 || track.artists.isEmpty()) throw SourceFailure("Missing title, artist or duration")
        val url = "https://www.jiosaavn.com/api.php".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("__call", "search.getResults")
            .addQueryParameter("_format", "json").addQueryParameter("_marker", "0")
            .addQueryParameter("api_version", "4").addQueryParameter("ctx", "android")
            .addQueryParameter("q", baseTitle(track.name) + " " + track.artists.first().name)
            .addQueryParameter("p", "1").addQueryParameter("n", "10").build()
        val key = track.id + "|" + track.durationMs + "|" + track.name + "|" + track.artistLine
        if ((synchronized(saavnMisses) { saavnMisses[key] } ?: Long.MIN_VALUE) > System.nanoTime()) throw SourceFailure("Recent unsuccessful match cached for 10 seconds")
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
        return match ?: throw SourceFailure(when {
            catalog["results"].arr.isEmpty() -> "Catalog returned no results"
            ids.isEmpty() -> "Catalog title, artist or duration mismatch"
            else -> "Song details had no matching playable rendition"
        })
    }

    private fun clean(value: String) = value.replace("&amp;", "&")
        .replace("&#039;", "'").replace("&#39;", "'").replace("&quot;", "\"")
        .replace("&nbsp;", " ").replace("’", "'")

    // Query the catalog once, then resolve only matching IDs in one batch.
    internal fun saavnIds(json: JsonElement, track: Track): Map<String, Boolean> =
        json["results"].arr.take(10).mapNotNull { row ->
            val info = row["more_info"]
            val id = row.str("id")
            if (!id.matches(Regex("[a-zA-Z0-9_-]{8}"))) return@mapNotNull null
            val credits = info["artistMap"]
            val artist = (credits["primary_artists"].arr + credits["featured_artists"].arr)
                .map { it.str("name") }.filter(String::isNotBlank).distinct().joinToString(", ")
                .ifBlank { info.str("primary_artists") }
            val candidate = com.app.shadetube.core.jsonOf("id" to id,
                "title" to clean(row.str("title")),
                "artist" to clean(artist), "duration" to info.long("duration"))
            if (bestId(listOf(candidate), track) == null) null else id to info.bool("320kbps")
        }.sortedByDescending { it.second }.distinctBy { it.first }.take(3).toMap()

    internal fun saavnMatch(json: JsonElement, track: Track, ids: Map<String, Boolean>? = null): DirectStream? {
        val rows = if (ids != null) json["data"].arr.filter { it.str("id") in ids }.take(3)
            else json["data"]["results"].arr.ifEmpty { json["results"].arr }.take(8)
        val candidates = rows.mapIndexed { i, row ->
            val artist = (row["artists"]["primary"].arr + row["artists"]["featured"].arr)
                .map { it.str("name") }.filter(String::isNotBlank).distinct().joinToString(", ")
                .ifBlank { listOf(row.str("primaryArtists"), row.str("featuredArtists")).filter(String::isNotBlank).joinToString(", ") }
            com.app.shadetube.core.jsonOf("id" to i.toString(), "title" to clean(row.str("name")),
                "artist" to clean(artist), "duration" to row.long("duration"))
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
}
