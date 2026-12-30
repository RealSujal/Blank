package com.app.shadetube.lyrics

import com.app.shadetube.ui.nowplaying.sungChars
import org.junit.Test
import org.junit.Assert.*

class StoryTimingTest {
    @Test fun preservesWordBoundariesAndSeeks() {
        val line=LyricLine(125,"A & B",listOf(LyricWord(125,"A & "),LyricWord(810,"B")))
        assertEquals(0f,sungChars(line,2000,125),.01f)
        assertEquals(4f,sungChars(line,2000,810),.01f)
        assertEquals(5f,sungChars(line,2000,2000),.01f)
        assertEquals(0f,sungChars(line,2000,0),.01f)
    }
}
