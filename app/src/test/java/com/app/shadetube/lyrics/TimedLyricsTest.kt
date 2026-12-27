package com.app.shadetube.lyrics

import org.junit.Assert.*
import org.junit.Test

class TimedLyricsTest {
    @Test fun waitingDotsFollowTheNextCue() {
        val lyrics = Lyrics(synced = true, lines = listOf(
            LyricLine(9000, "First"), LyricLine(12000, ""), LyricLine(18000, "Next")))
        assertEquals(listOf(0, 0, 1, 2, 2), listOf(0, 2999, 3000, 6000, 8999).map { waitingStep(lyrics, it) })
        assertEquals(0, waitingStep(lyrics, 12000))
        assertEquals(1, waitingStep(lyrics, 14000))
        assertEquals(2, waitingStep(lyrics, 16000))
        assertEquals(-1, waitingStep(lyrics, 24000))
    }

    @Test fun timedLines() {
        val xml = """<tt><body dur="3:10"><p begin="0:03.2"><span>Hello</span> there</p><p begin="10s">Again</p></body></tt>"""
        val lines = TimedFallback.parse(xml, 190)!!.lines
        assertEquals("Hello there", lines.first().text)
        assertEquals(3200, lines.first().timeMs)
        assertNull(TimedFallback.parse(xml, 250))
        assertNull(TimedFallback.parse("<!DOCTYPE tt>" + xml, 190))
    }
}
