package com.app.shadetube.playback

import com.app.shadetube.core.*
import com.app.shadetube.catalog.Track
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MuzoTest {
    @Test fun mapsAlternateFieldsWithoutRelaxingMatching() {
        val track = Track(name = "Tone", artists = listOf(com.app.shadetube.catalog.ArtistRef(name = "Example")), durationMs = 180000)
        val payload = parseJsonOrNull("""{"data":{"tracks":[{"videoId":"test-id","artists":[{"name":"Example"}],"name":"Tone","durationMs":180000}]}}""")!!
        val rows = Muzo.tracks(payload)
        assertEquals("test-id", AudioAddon.bestId(rows, track))
        assertNull(AudioAddon.bestId(rows, track.copy(name = "Different")))
    }

    @Test fun balanceHandlesFractionsAndZero() {
        val c = DailyCredits.parse(jsonOf("dailyLimit" to 100, "usageToday" to 7.25), null, null, 1)!!
        assertFalse(c.copy(remaining = 1.0).covers(true))
        assertTrue(c.copy(remaining = 1.0).covers(false))
        assertTrue(c.copy(remaining = 1.25).covers(true))
        assertEquals(92.75, c.remaining, .001)
        assertEquals(7.25, c.used, .001)
        assertEquals(0.0, DailyCredits.parse(null, "100", "0", 2)!!.remaining, .001)
        assertNull(DailyCredits.parse(null, "100", "130", 2))
        assertNull(DailyCredits.parse(null, null, null, 2))
    }

    @Test fun coalesceAndExpire() = runBlocking {
        var now = 0L
        val cache = PaidLookup<Int> { now }
        val count = java.util.concurrent.atomic.AtomicInteger()
        val jobs = List(12) { async { cache.get("same") { delay(10); count.incrementAndGet() } } }
        assertTrue(jobs.awaitAll().all { it == 1 })
        assertEquals(1, cache.get("same") { error("duplicate") })
        now = 61_000_000_000L
        assertEquals(2, cache.get("same") { count.incrementAndGet() })
        cache.clear()
    }

    @Test fun missesAreShared() = runBlocking {
        val cache = PaidLookup<String?>()
        assertNull(cache.get("missing") { null })
        assertNull(cache.get("missing") { error("duplicate") })
    }

    @Test fun oneLosslessLookupThenFallback() = runBlocking {
        val sources = listOf(AudioSource("m", "Muzo"), AudioSource(AudioAddon.JIO))
        val tried = mutableListOf<String>()
        val hit = AudioAddon.first(sources, Track(), AudioQuality.Lossless) { id, _, tier ->
            tried.add(id + "/" + tier)
            if (id == AudioAddon.JIO) DirectStream("test") else null
        }
        assertEquals(listOf("m/lossless", AudioAddon.JIO + "/high"), tried)
        assertEquals(AudioAddon.JIO, hit?.provider?.secret)
        assertNull(AudioAddon.first(sources.take(1), Track(), AudioQuality.High) { _, _, _ -> error("paid lookup") })
    }
}
