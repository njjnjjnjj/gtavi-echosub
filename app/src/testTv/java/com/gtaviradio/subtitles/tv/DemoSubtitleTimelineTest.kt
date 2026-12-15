package com.gtaviradio.subtitles.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DemoSubtitleTimelineTest {
    @Test fun displayNeverDisappearsBetweenCues() {
        assertEquals(null, DemoSubtitleTimeline.at(4_000, 0))
        val displayed = DemoSubtitleTimeline.displayAt(4_000, 0)
        org.junit.Assert.assertTrue(displayed.text.contains("0:04"))
        org.junit.Assert.assertTrue(displayed.source.isNotBlank())
    }

    @Test fun displayTimerContinuesAcrossLoops() {
        org.junit.Assert.assertTrue(DemoSubtitleTimeline.displayAt(61_000, 0).text.contains("1:01"))
        assertNotEquals(DemoSubtitleTimeline.displayAt(0, 0), DemoSubtitleTimeline.displayAt(1_000, 0))
    }

    @Test fun displayExistsBeforeDelayedFirstCue() {
        org.junit.Assert.assertTrue(DemoSubtitleTimeline.displayAt(0, 500).text.isNotBlank())
    }

    @Test fun startsImmediatelyWithoutOffset() {
        assertEquals("Demo radio: welcome to Los Santos.", DemoSubtitleTimeline.at(0, 0)?.source)
    }

    @Test fun clearsDuringGapAndAdvances() {
        assertNull(DemoSubtitleTimeline.at(4_000, 0))
        assertNotEquals(DemoSubtitleTimeline.at(0, 0), DemoSubtitleTimeline.at(5_000, 0))
    }

    @Test fun loopsAfterTwentySeconds() {
        assertEquals(DemoSubtitleTimeline.at(0, 0), DemoSubtitleTimeline.at(20_000, 0))
    }

    @Test fun positiveOffsetDelaysBothEntryAndExit() {
        assertNull(DemoSubtitleTimeline.at(499, 500))
        assertEquals(DemoSubtitleTimeline.at(0, 0), DemoSubtitleTimeline.at(500, 500))
        assertNull(DemoSubtitleTimeline.at(4_500, 500))
    }

    @Test fun negativeOffsetAdvancesBothEntryAndExit() {
        assertNull(DemoSubtitleTimeline.at(3_500, -500))
        assertEquals(DemoSubtitleTimeline.at(5_000, 0), DemoSubtitleTimeline.at(4_500, -500))
    }

    @Test fun clampsOffsetsAtFiveHundredMilliseconds() {
        assertEquals(DemoSubtitleTimeline.at(500, 500), DemoSubtitleTimeline.at(500, 900))
        assertEquals(DemoSubtitleTimeline.at(4_500, -500), DemoSubtitleTimeline.at(4_500, -900))
    }
}
