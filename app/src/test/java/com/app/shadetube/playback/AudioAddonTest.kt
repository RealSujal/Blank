package com.app.shadetube.playback

import com.app.shadetube.catalog.ArtistRef
import com.app.shadetube.catalog.Track
import com.app.shadetube.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AudioAddonTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun parallelFallbackPreservesQualityOrder() = runTest {
        val sources = listOf(AudioSource("fixture", strictFlac = true), AudioSource(AudioAddon.JIO))
        val hit = AudioAddon.quick(sources, track, AudioQuality.Lossless, {}) { id, _, _ ->
            delay(if (id == AudioAddon.JIO) 100 else 900)
            DirectStream("https://example.invalid/test")
        }
        assertEquals("lossless", hit?.tier)
        val start = testScheduler.currentTime
        val fallback = AudioAddon.quick(sources, track, AudioQuality.Lossless, {}) { id, _, _ ->
            delay(if (id == AudioAddon.JIO) 500 else 3000)
            DirectStream("https://example.invalid/test")
        }
        assertEquals(AudioAddon.JIO, fallback?.provider?.secret)
        assertTrue(testScheduler.currentTime - start < 1200)
        assertNull(AudioAddon.quick(sources, track, AudioQuality.Lossless, {}) { _, _, _ -> null })
    }

    @Test fun slowLosslessSurvivesMissingAac() = runTest {
        val sources = listOf(AudioSource("fixture", strictFlac = true), AudioSource(AudioAddon.JIO))
        val result = AudioAddon.quick(sources, track, AudioQuality.Lossless, {}) { id, _, _ ->
            if (id == AudioAddon.JIO) null else {
                delay(2400)
                DirectStream("https://example.invalid/slow")
            }
        }
        assertEquals("lossless", result?.tier)
    }

    @Test fun backgroundLookupPrefersStrictThenAacAndNeverUpgradesNormal() = runTest {
        val sources = listOf(AudioSource("fixture", strictFlac = true), AudioSource(AudioAddon.JIO))
        val seen = mutableListOf<String>()
        val hit = AudioAddon.upgrade(sources, track, AudioQuality.Lossless, "normal") { p, tier ->
            seen.add(p.secret + "/" + tier)
            if (p.secret == AudioAddon.JIO) DirectStream("https://example.invalid/test") else null
        }
        assertEquals(listOf("fixture/lossless", "${AudioAddon.JIO}/high"), seen)
        assertEquals(AudioAddon.JIO, hit?.provider?.secret)
        assertNull(AudioAddon.upgrade(sources, track, AudioQuality.Normal, "normal") { _, _ -> error("unexpected request") })
        assertFalse(AudioAddon.validHeader(ByteArray(42), "lossless"))
        assertFalse(AudioAddon.validHeader("fLaC".toByteArray(), "lossless"))
    }

    @Test fun strictManifestAndFallback() = runTest {
        val manifest = parseJsonOrNull("""{"settings":[{"key":"quality","options":[{"value":"strict"}]}]}""")!!
        assertTrue(AudioAddon.supportsStrictFlac(manifest))
        assertFalse(AudioAddon.supportsStrictFlac(jsonOf("name" to "Lossless FLAC")))
        val source = AudioSource("fixture", strictFlac = true)
        val settings = Settings.fromJson(Settings(audioSources = listOf(source)).toJson())
        assertEquals(source, settings.audioSources.single())
        val song = track.copy(id = "spotify:track:one")
        val sources = AudioAddon.sources(settings, song)
        val requests = mutableListOf<String>()
        val result = AudioAddon.first(sources, song, AudioQuality.Lossless) { id, _, quality ->
            requests.add("$id/$quality")
            null
        }
        assertNull(result)
        assertEquals(listOf("fixture/strict", "${AudioAddon.JIO}/high"), requests)
        val hit = AudioAddon.first(sources, song, AudioQuality.Lossless) { id, _, quality ->
            assertEquals("fixture/strict", "$id/$quality")
            DirectStream("https://example.invalid/sample.flac")
        }
        assertEquals(source, hit?.provider)
    }

    @Test fun onlyJioIsBundledBeforeYoutube() {
        val spotify = track.copy(id = "spotify:track:one")
        val sources = AudioAddon.sources(Settings(), spotify)
        assertEquals(AudioAddon.JIO, sources.single().secret)
        assertEquals(listOf(AudioQuality.High), AudioAddon.qualities(sources.single()))
        assertTrue(AudioAddon.sources(Settings(jioSaavn = false), spotify).isEmpty())
        assertTrue(AudioAddon.sources(Settings(), track).isEmpty())
    }

    @Test fun directCatalogRejectsOtherVersionsAndHonorsRenditions() {
        val song = Track(id = "spotify:track:one", name = "Demo", artists = listOf(ArtistRef(name = "Band")), durationMs = 180000)
        val raw = """{"results":[{"id":"abcd1234","title":"Demo","more_info":{"duration":"180","320kbps":"true","artistMap":{"primary_artists":[{"name":"Band"}]}}}]}"""
        fun ids(value: String) = JioSaavnProvider.saavnIds(parseJsonOrNull(value)!!, song)
        assertEquals(mapOf("abcd1234" to true), ids(raw))
        assertTrue(ids(raw.replace("Demo", "Demo Live")).isEmpty())
        val details = parseJsonOrNull("""{"data":[{"id":"abcd1234","name":"Demo","duration":180,"primaryArtists":"Band","downloadUrl":[{"quality":"320kbps","url":"https://aac.saavncdn.com/test"}]}]}""")!!
        assertEquals(ids(raw), ids(raw.replace("Band", "Band&nbsp;")))
        assertEquals(ids(raw), ids(raw.replace("Demo", "Demo&nbsp;")))
        val duet = song.copy(artists = song.artists + ArtistRef(name = "Guest"))
        val withGuest = raw.replace("primary_artists", """featured_artists":[{"name":"Guest"}],"primary_artists""")
        val duetIds = JioSaavnProvider.saavnIds(parseJsonOrNull(withGuest)!!, duet)
        assertEquals(ids(raw), duetIds)
        assertTrue(JioSaavnProvider.saavnIds(parseJsonOrNull(withGuest)!!, song).isEmpty())
        val duetDetails = parseJsonOrNull(details.toString().replace("primaryArtists", """featuredArtists":"Guest","primaryArtists"""))!!
        assertNotNull(JioSaavnProvider.saavnMatch(duetDetails, duet, duetIds))
        assertNotNull(JioSaavnProvider.saavnMatch(details, song, ids(raw)))
        assertNull(JioSaavnProvider.saavnMatch(details, song, ids(raw.replace("true", "false"))))
        assertNull(JioSaavnProvider.saavnMatch(details, song, emptyMap()))
    }

    @Test fun saavnOnlyAcceptsMatchingCdnStreams() {
        val song = Track(id = "spotify:track:one", name = "Demo", artists = listOf(ArtistRef(name = "Band")), durationMs = 180000)
        val raw = """{"data":{"results":[{"name":"Demo","duration":180,"artists":{"primary":[{"name":"Band"}]},"downloadUrl":[{"quality":"320kbps","url":"https://aac.saavncdn.com/test"}]}]}}"""
        fun match(value: String) = JioSaavnProvider.saavnMatch(parseJsonOrNull(value)!!, song)
        assertNotNull(match(raw))
        val row = raw.substringAfter("results\":[").substringBeforeLast("]}}")
        val low = row.replace("320kbps", "160 kbps").replace("/test", "/low")
        val both = raw.replace(row, low + "," + row)
        assertEquals("https://aac.saavncdn.com/test", match(both)?.url)
        assertEquals("https://aac.saavncdn.com/low", match(raw.replace(row, low + "," + row.replace("Demo", "Demo Live")))?.url)
        assertNull(match(raw.replace("Demo", "Demo Live")))
        assertNull(match(raw.replace("aac.saavncdn.com", "example.org")))
        assertNull(match(raw.replace("https:", "http:")))
        val config = Settings(audioSources = listOf(AudioSource("test", "Muzo")))
        assertEquals(listOf("Muzo", "JioSaavn"), AudioAddon.sources(config, song).map { it.name })
        assertEquals(1, AudioAddon.sources(config.copy(jioSaavn = false), song).size)
    }

    @Test fun muzoStartsFirstButManualOrderingSurvivesReload() {
        val other = AudioSource("other", "Other")
        val muzo = AudioSource("example", "Muzo Data")
        val old = com.app.shadetube.core.jsonOf("audioSources" to listOf(other.json(), muzo.json()))
        val loaded = com.app.shadetube.core.Settings.fromJson(old)
        assertEquals(listOf(muzo, other), loaded.audioSources)
        val changed = loaded.copy(audioSources = listOf(other, muzo))
        assertEquals(changed.audioSources, com.app.shadetube.core.Settings.fromJson(changed.toJson()).audioSources)
    }

    private val track = Track(name = "Saza-E-Maut", artists = listOf(ArtistRef(name = "KR\$NA"), ArtistRef(name = "Raftaar")), durationMs = 180000)
    private fun row(title: String = track.name, artist: String = "KR\$NA & Raftaar", seconds: Int = 180, id: String = "ok") =
        jsonOf("title" to title, "artist" to artist, "duration" to seconds, "id" to id)

    @Test fun rejectsWrongEditAndArtist() {
        for (version in listOf("Live", "Remix", "Sped Up", "Acoustic", "Remastered", "Instrumental")) {
            assertNull(AudioAddon.bestId(listOf(row(title = "${track.name} ($version)")), track))
        }
        for (bad in listOf(row(artist = "KR\$NA"), row(artist = "Raftaar, KR\$NA"), row(seconds = 0),
            row(seconds = 185), row(seconds = 1000), row(id = ".."))) {
            assertNull(AudioAddon.bestId(listOf(bad), track))
        }
    }

    @Test fun creditsInTitleAndMillisecondDurations() {
        assertEquals("ok", AudioAddon.bestId(listOf(row(title = track.name + " (feat. Raftaar)", artist = "KR\$NA", seconds = 180000)), track))
        assertNull(AudioAddon.bestId(listOf(row(title = track.name + " (feat. Wrong)", artist = "KR\$NA")), track))
    }

    @Test fun ranksAccurateCreditsAndLength() {
        val candidates = listOf(row(seconds = 178, id = "far"), row(title = "SAZA E MAUT", artist = "KR\$NA feat. Raftaar"))
        assertEquals("ok", AudioAddon.bestId(candidates, track))
    }

    @Test fun removesOnlyRetiredRelays() {
        val old = jsonOf("audioSources" to listOf(
            jsonOf("secret" to "retired", "tidalRelay" to true),
            jsonOf("secret" to "disabled", "clashgram" to true), jsonOf("secret" to "keep")
        ))
        assertEquals("keep", Settings.fromJson(old).audioSources.single().secret)
    }

    @Test fun migrationAndOrder() {
        val old = Settings.fromJson(jsonOf("audioAddonSecret" to "one"))
        assertEquals("one", old.audioSources.single().secret)
        val list = listOf(AudioSource("two", enabled = false, tier = "high", strictFlac = true), old.audioSources.single())
        val saved = old.copy(audioSources = list).toJson()
        assertEquals(list, Settings.fromJson(saved).audioSources)
        assertNull(saved["audioAddonSecret"])
    }

    @Test fun timeoutAdvancesAndDisabledSourcesStaySilent() = runTest {
        val tried = mutableListOf<String>()
        val list = listOf(AudioSource("off", enabled = false), AudioSource("slow"), AudioSource("fast", tier = "high"))
        val hit = AudioAddon.first(list, track, AudioQuality.Lossless) { id, _, tier ->
            tried.add(id)
            if (id == "slow") delay(8000)
            DirectStream(tier)
        }
        assertEquals(listOf("slow", "fast"), tried)
        assertEquals("high", hit?.audio?.url)
        assertTrue(testScheduler.currentTime < 3600)
        val normal = AudioAddon.first(list, track, AudioQuality.Normal) { _, _, tier -> DirectStream(tier) }
        assertEquals("normal", normal?.audio?.url)
    }

    @Test fun triesEverySourceBeforeDroppingQuality() = runTest {
        val tried = mutableListOf<String>()
        val sources = listOf(AudioSource("a"), AudioSource("b"))
        AudioAddon.first(sources, track, AudioQuality.Lossless) { id, _, tier ->
            tried.add("$id/$tier")
            null
        }
        assertEquals(listOf("a/lossless", "b/lossless", "a/high", "b/high", "a/normal", "b/normal"), tried)
    }

    @Test fun strictFlacDoesNotOverrideLowerQuality() = runTest {
        val flac = AudioSource("flac", strictFlac = true, tier = "lossless")
        for (quality in listOf(AudioQuality.Normal, AudioQuality.High)) {
            assertNull(AudioAddon.first(listOf(flac), track, quality) { _, _, _ -> error("unexpected FLAC request") })
        }
    }

    @Test fun builtinOrderAndSwitchesRoundTrip() {
        val settings = Settings(youtubeEnabled = false, youtubePosition = 0, jioPosition = 1,
            audioSources = listOf(AudioSource("custom")))
        val rows = AudioAddon.ordered(Settings.fromJson(settings.toJson()))
        assertEquals(listOf(AudioAddon.YOUTUBE, AudioAddon.JIO, "custom"), rows.map { it.secret })
        assertEquals(false, rows.first().enabled)
    }

    @Test fun preparationWaitsForLosslessWithoutStartingAnotherSource() = runTest {
        val calls = mutableListOf<String>()
        val hit = AudioAddon.first(listOf(AudioSource("a"), AudioSource("b")), track,
            AudioQuality.Lossless, preparing = true) { id, _, tier ->
            calls += id + "/" + tier
            delay(4000)
            DirectStream(id)
        }
        assertEquals(listOf("a/lossless"), calls)
        assertEquals("a", hit?.audio?.url)
    }

    @Test fun manualSelectionAndOverallDeadline() = runTest {
        val list = List(5) { AudioSource("s$it", tier = "high") }
        val hit = AudioAddon.first(list, track, AudioQuality.Lossless, "s2") { id, _, tier -> DirectStream("$id/$tier") }
        assertEquals("s2/lossless", hit?.audio?.url)
        assertNull(AudioAddon.first(list, track, AudioQuality.High) { _, _, _ -> delay(6000); null })
        assertTrue(testScheduler.currentTime <= 3600)
    }
    @Test fun failedProviderDoesNotBlockNextOrRepeatSecrets() = runTest {
        val tried = mutableListOf<String>()
        val sources = listOf("a", "a", "b", "c").map { AudioSource(it) }
        val hit = AudioAddon.first(sources, track, AudioQuality.High) { id, _, _ ->
            tried.add(id)
            if (id == "a") throw java.io.IOException()
            if (id == "b") delay(5000)
            DirectStream(id)
        }
        assertEquals(listOf("a", "b", "c"), tried)
        assertEquals("c", hit?.audio?.url)
    }
}
