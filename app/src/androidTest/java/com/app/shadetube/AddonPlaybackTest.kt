package com.app.shadetube

import androidx.test.platform.app.InstrumentationRegistry
import com.app.shadetube.catalog.ArtistRef
import com.app.shadetube.catalog.Track
import com.app.shadetube.core.AudioQuality
import com.app.shadetube.core.SettingsStore
import com.app.shadetube.core.Settings
import com.app.shadetube.youtube.Match
import com.app.shadetube.youtube.MatchFailure
import com.app.shadetube.youtube.Resolved
import com.app.shadetube.youtube.ResolvedStream
import com.app.shadetube.playback.*
import kotlinx.coroutines.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Opt-in on a disposable debug install only. Never pass a bearer URL in instrumentation arguments. */
class AddonPlaybackTest {
    @Test fun automaticCalibrationUpgrade() = calibration(null)
    @Test fun simulatedJioFallback() = calibration(true)
    @Test fun simulatedYoutubeFallback() = calibration(false)

    private fun calibration(simulatedJio: Boolean?) = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val file = File(ctx.cacheDir, "calibration-source")
        assumeTrue(ctx.packageName.endsWith(".upgradepreview") && file.isFile)
        val link = try { file.readText().trim() } finally { file.delete() }
        val provider = AudioAddon.add(link)
        val track = Track(id = if (simulatedJio == null) "calibration" else "spotify:track:fixture", name = "Blank Calibration",
            artists = listOf(ArtistRef(name = "Blank Test")), durationMs = 20000)
        var config = Settings(jioSaavn = simulatedJio != null, audioSources = if (simulatedJio == null) emptyList() else listOf(provider))
        var usedResolver = false
        var triedJio = false
        val fallback = object : TrackStreamResolver {
            override suspend fun resolve(track: Track, allowWebm: Boolean, lowQuality: Boolean): Result<Resolved> {
                // Simulate a late provider without involving an external music catalog.
                usedResolver = true
                if (simulatedJio == null) config = config.copy(audioSources = listOf(provider))
                val audio = ResolvedStream("tone", link.substringBeforeLast('/') + "/base.wav",
                    320044L, "audio/wav", "pcm", 128, 0, null, Long.MAX_VALUE, "fixture", 0)
                return Result.success(Resolved(Match("tone", track.name), audio))
            }
            override suspend fun stream(videoId: String, allowWebm: Boolean, lowQuality: Boolean, bypassCache: Boolean):
                Result<ResolvedStream> = Result.failure(IllegalStateException("unexpected retry"))
            override suspend fun cachedMatch(trackId: String): Match? = null
            override suspend fun pin(trackId: String, match: Match) = Unit
            override fun failureOf(t: Throwable) = MatchFailure.NoMatch
        }
        withContext(Dispatchers.Main) {
            val engine = com.app.shadetube.playback.engine.ExoEngine(ctx)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
            val player = Player(engine, fallback, scope, settings = { config }, updateSettings = { config = it(config) })
            try {
                if (simulatedJio != null) {
                    player.findUpgrade = { _, _, _ -> null }
                    player.initialLookup = { id, _, _ ->
                        if (id == AudioAddon.JIO) triedJio = true
                        if (simulatedJio && id == AudioAddon.JIO)
                            DirectStream(link.substringBeforeLast('/') + "/base.wav") else null
                    }
                }
                player.playContext(listOf(track), 0, PlayContext("test", "Calibration"))
                withTimeout(10000L) {
                    while (engine.inputFormat()?.rate != 8000 || engine.positionMs() < 100) delay(25)
                }
                if (simulatedJio != null) {
                    check(triedJio && usedResolver != simulatedJio)
                    inst.sendStatus(2, android.os.Bundle().apply {
                        putString("AudioCheck", "Synthetic fallback Jio attempted, YouTube resolver used=" + usedResolver)
                    })
                    return@withContext
                }
                val before = engine.positionMs()
                var lastPosition = before
                var lastProgress = android.os.SystemClock.elapsedRealtime()
                withTimeout(15000L) {
                    while (engine.inputFormat()?.badge != "Hi-Res Lossless" || engine.positionMs() < 1400) {
                        delay(25)
                        val position = engine.positionMs()
                        val now = android.os.SystemClock.elapsedRealtime()
                        check(position >= lastPosition - 80 && now - lastProgress < 350)
                        if (position > lastPosition) lastProgress = now
                        lastPosition = position
                    }
                }
                inst.sendStatus(2, android.os.Bundle().apply {
                    putString("AudioCheck", "Automatic 8000 Hz PCM at $before ms to ${engine.inputFormat()} at ${engine.positionMs()} ms")
                })
            } finally {
                player.stopAndClear()
                scope.cancel()
                engine.release()
            }
        }
    }

    /** Opt in with a private manifest in the test installation's cache. */
    @Test fun calibrationPlayback() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val file = File(ctx.cacheDir, "calibration-source")
        assumeTrue(ctx.packageName.endsWith(".upgradepreview") && file.isFile)
        val link = try { file.readText().trim() } finally { file.delete() }
        val provider = AudioAddon.add(link)
        check(provider.strictFlac)
        val track = Track(id = "calibration", name = "Blank Calibration",
            artists = listOf(ArtistRef(name = "Blank Test")), durationMs = 20000)
        val hit = checkNotNull(AudioAddon.upgrade(listOf(provider), track, AudioQuality.Lossless, "high"))
        withContext(Dispatchers.Main) {
            val engine = com.app.shadetube.playback.engine.ExoEngine(ctx)
            try {
                engine.open(EngineSource(1L, EngineSource.Kind.Direct, hit.audio.url,
                    isAddon = true, durationMsHint = 20000, track = track), 0L, true)
                withTimeout(12000) {
                    while (engine.positionMs() < 1200 || engine.inputFormat()?.badge == null) delay(50)
                }
                val f = checkNotNull(engine.inputFormat())
                inst.sendStatus(2, android.os.Bundle().apply {
                    putString("AudioCheck", "Calibration $f badge=${f.badge} position=${engine.positionMs()}")
                })
                check(f.rate == 96000 && f.bits == 24 && f.channels == 2 && f.codec == "FLAC")
            } finally { engine.release() }
        }
    }

    @Test fun rejectUnsafeSources() {
        for (url in listOf("http://example.org", "https://localhost", "https://127.0.0.1",
            "https://[::1]", "https://192.168.0.1", "https://user:pass@example.org",
            "https://example.org/#secret", "https://example.org/" + "a".repeat(4096))) {
            check(AudioAddon.manifestUrl(url) == null)
        }
        val base = "https://example.org/provider/"
        check(AudioAddon.manifestUrl(base).toString() == base + "manifest.json")
        check(AudioAddon.manifestUrl(base + "manifest.json").toString() == base + "manifest.json")
    }

    @Test fun livePlayback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File(context.cacheDir, "source-probe")
        assumeTrue(context.packageName == "com.realsujal.blank.debug" && input.isFile)
        val url = try { input.readText().trim() } finally { input.delete() }
        val provider = try { AudioAddon.add(url) } catch (_: Exception) { error("manifest failed") }
        val secret = provider.secret
        check(AddonSecret.open(secret) == AudioAddon.manifestUrl(url).toString())
        val sonora = AudioAddon.add("https://api.sonora.shehriyar.ink/lossless/manifest.json")
        val access = try { AudioAddon.test(sonora.secret); "search ok" }
            catch (_: AudioAddon.AccessRequired) { "pass required" }
            catch (_: java.io.IOException) { "unreachable" }
        val original = SettingsStore.current
        val track = Track(id = "probe-blank", name = "Blinding Lights",
            artists = listOf(ArtistRef(name = "The Weeknd")), durationMs = 202000)
        val player = withContext(Dispatchers.Main) { AppGraph.player }
        suspend fun report(stage: String): StreamFacts {
            val facts = withTimeout(6500L) {
                while (player.facts.value == null) delay(150)
                checkNotNull(player.facts.value)
            }
            InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                putString("AudioCheck", "$stage codec=${facts.codec} depth=${facts.bits} rate=${facts.rate} channels=${facts.channels} badge=${facts.badge} Sonora=$access")
            })
            return facts
        }
        try {
            SettingsStore.update { it.copy(quality = AudioQuality.High, meteredQuality = AudioQuality.High,
                audioSources = listOf(provider), preloadNext = true) }
            check(!SettingsStore.current.toJson().toString().contains(url))
            check(AudioAddon.resolve(secret, track) != null) { "search or stream failed" }
            check(AudioAddon.resolve(secret, track.copy(durationMs = 12000)) == null)
            withContext(Dispatchers.Main) {
                var matchedVideo = ""
                for (label in listOf("addon", "invalid", "mismatch")) {
                    val fallback = label != "addon"
                    SettingsStore.update { it.copy(audioSources = if (label == "invalid") listOf(provider.copy(secret = "invalid")) else listOf(sonora, provider)) }
                    val request = if (label == "mismatch") {
                        check(matchedVideo.isNotBlank())
                        track.copy(id = "probe-mismatch", durationMs = 12000, videoId = matchedVideo)
                    } else track.copy(id = "probe-$label")
                    player.playContext(if (!fallback) listOf(request, Track(id = "next", name = "Saza-E-Maut", durationMs = 180000,
                        artists = listOf(ArtistRef(name = "KR\$NA"), ArtistRef(name = "Raftaar")))) else listOf(request), 0, PlayContext.QUEUE)
                    var passed = false
                    for (i in 1..120) {
                        delay(250)
                        if (player.statusNow == Status.Error) break
                        if (player.statusNow == Status.Playing && player.position.value.positionMs >= 3500L) {
                            check((player.currentStream != null) == fallback) { "$label unexpected source" }
                            if (label == "invalid") matchedVideo = player.currentMatch?.videoId.orEmpty()
                            android.util.Log.i("BlankProbe", "$label positionMs=${player.position.value.positionMs} youtube=${player.currentStream != null}")
                            passed = true
                            break
                        }
                    }
                    check(passed) { "$label playback failed: ${player.statusNow}, resolvedYouTube=${player.currentStream != null}" }
                    if (!fallback) {
                        check(player.source.value.addonName == provider.name)
                        val high = report("High")
                        check(high.codec == "AAC" && high.badge == null)
                        val at = player.positionMs()
                        player.switchSource(AudioQuality.Lossless, secret)
                        withTimeout(15000) {
                            while (player.statusNow != Status.Playing || player.positionMs() < at + 1000) delay(150)
                        }
                        check(player.source.value.requestedTier == "lossless")
                        val lossless = report("Lossless")
                        check(lossless.codec == "FLAC" && lossless.badge != null)
                        player.seek(182000)
                        withTimeout(14000) { while (player.preloadedAddonId != "next") delay(200) }
                        player.next()
                        withTimeout(12000) { while (player.statusNow != Status.Playing) delay(200) }
                        check(player.currentTrack?.id == "next" && player.source.value.addonName == provider.name)
                        val next = report("Next")
                        check(next.codec == "AAC" && next.badge == null)
                    } else {
                        check(report(label).badge == null)
                    }
                    player.stopAndClear()
                    check(player.facts.value == null)
                }
            }
        } finally {
            withContext(Dispatchers.Main) { player.stopAndClear() }
            SettingsStore.update { original }
            SettingsStore.flush()
        }
    }
}
