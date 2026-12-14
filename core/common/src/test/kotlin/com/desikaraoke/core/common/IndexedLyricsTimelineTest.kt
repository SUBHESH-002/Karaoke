package com.desikaraoke.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IndexedLyricsTimelineTest {

    @Test
    fun findsExactLineWordAndNextPreview() {
        val line1 = LyricLine(
            id = "1",
            text = "दिल मेरा",
            startSec = 1.0,
            endSec = 3.0,
            words = listOf(
                LyricWord("दिल", 1.0, 1.8),
                LyricWord("मेरा", 1.9, 3.0)
            )
        )
        val line2 = LyricLine(
            id = "2",
            text = "चुराया क्यों",
            startSec = 6.0,
            endSec = 8.0,
            words = listOf(
                LyricWord("चुराया", 6.0, 7.0),
                LyricWord("क्यों", 7.1, 8.0)
            )
        )
        val timeline = IndexedLyricsTimeline(listOf(line1, line2))

        val beforeStart = timeline.findAt(0.4)
        assertNull(beforeStart.line)
        assertEquals("दिल मेरा", beforeStart.nextLine?.text)

        val atSecondWord = timeline.findAt(2.2)
        assertEquals(0, atSecondWord.lineIndex)
        assertEquals(1, atSecondWord.wordIndex)
        assertEquals("मेरा", atSecondWord.word?.text)
        assertEquals("चुराया क्यों", atSecondWord.nextLine?.text)

        val betweenLines = timeline.findAt(4.5)
        assertNull(betweenLines.line)
        assertEquals("चुराया क्यों", betweenLines.nextLine?.text)
    }
}
