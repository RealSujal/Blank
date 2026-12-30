package com.app.shadetube.playback
import com.app.shadetube.catalog.Track
import com.app.shadetube.core.Http
import com.app.shadetube.core.arr
import com.app.shadetube.core.get
import okhttp3.HttpUrl
import com.app.shadetube.playback.AudioAddon.read
import com.app.shadetube.playback.AudioAddon.endpoint
import com.app.shadetube.playback.AudioAddon.SourceFailure
import com.app.shadetube.playback.AudioAddon.bestId
import com.app.shadetube.playback.AudioAddon.baseTitle

internal object ManifestCatalog {
    suspend fun findMatch(manifest: HttpUrl, track: Track): String? {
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
}
