package com.app.shadetube.lyrics

import com.app.shadetube.core.Http
import com.app.shadetube.core.parseJsonOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal object Lastwave {
    const val NAME = "Lastwave Lyrics"
    private const val AGENT = "Blank/0.1.10 (https://github.com/RealSujal/Blank; freaky.businessss@gmail.com)"
    private val retryAt = AtomicLong(0)
    private val client by lazy {
        Http.client.newBuilder().followRedirects(false).callTimeout(5, TimeUnit.SECONDS).build()
    }

    suspend fun fetch(q: LyricsQuery): ProviderResult {
        if (q.title.isBlank() || q.artist.isBlank()) return ProviderResult.notFound
        if (System.currentTimeMillis() < retryAt.get()) return ProviderResult.failed
        currentCoroutineContext().ensureActive()
        val url = "https://clashgram.org/api/get?track_name=" + Http.urlEncode(q.title) +
            "&artist_name=" + Http.urlEncode(q.artist) +
            if (q.durationSec > 0) "&duration=" + q.durationSec else ""
        val request = Request.Builder().url(url).header("User-Agent", AGENT).header("Accept","application/json").build()
        return try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> ProviderResult.notFound
                    429 -> {
                        val seconds = response.header("Retry-After")?.toLongOrNull() ?: 60L
                        retryAt.set(System.currentTimeMillis() + seconds.coerceIn(1L,86400L)*1000L)
                        ProviderResult.failed
                    }
                    200 -> {
                        val body = response.peekBody(524289).bytes()
                        if (body.size > 524288) return ProviderResult.failed
                        parse(body.decodeToString(), q)?.let { ProviderResult.found(it) } ?: ProviderResult.failed
                    }
                    else -> ProviderResult.failed
                }
            }
        } catch (_: java.io.IOException) {
            ProviderResult.failed
        }
    }

    internal fun parse(raw: String, q: LyricsQuery): Lyrics? {
        val record = parseJsonOrNull(raw) as? JsonObject ?: return null
        fun field(key: String) = (record[key] as? JsonPrimitive)?.content
        fun normalize(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val title = field("trackName") ?: field("name") ?: return null
        if (normalize(title) != normalize(q.title)) return null
        val artist = field("artistName") ?: return null
        if (normalize(artist) != normalize(q.artist) && artist.split(","," & ").none { normalize(it) == normalize(q.artist) }) return null
        val duration = field("duration")?.toDoubleOrNull()
        if (q.durationSec > 0 && duration != null && duration > 0 && kotlin.math.abs(duration-q.durationSec)>6) return null
        val lyrics = Lrclib.fromRecord(record) ?: return null
        if (!lyrics.synced || lyrics.lines.size !in 2..2000) return null
        if (q.durationSec > 0 && lyrics.lines.last().timeMs > q.durationSec*1000L+5000) return null
        return lyrics.copy(source = NAME)
    }
}
