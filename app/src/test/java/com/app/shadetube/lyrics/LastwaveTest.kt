package com.app.shadetube.lyrics

import org.junit.Test
import org.junit.Assert.*

class LastwaveTest {
    private val query = LyricsQuery("fixture","Fixture","Blank",durationSec=97)
    private val data = """{"trackName":"Fixture","artistName":"Blank","duration":97,"syncedLyrics":"[00:01.00]First cue\n[00:02.50]Second cue"}"""
    @Test fun matchesAndAligns() {
        val l = checkNotNull(Lastwave.parse(data,query))
        assertEquals(Lastwave.NAME,l.source)
        assertEquals(0,activeLine(l,2499))
        assertEquals(1,previewLine(l,2500))
    }
    @Test fun rejectsWrongRecordingAndPlainText() {
        assertNull(Lastwave.parse(data,query.copy(title="Other")))
        assertNull(Lastwave.parse(data,query.copy(artist="Other")))
        assertNull(Lastwave.parse(data,query.copy(durationSec=110)))
        assertNull(Lastwave.parse(data.replace("syncedLyrics","plainLyrics"),query))
    }
}
