package com.gtaviradio.subtitles.tv

import org.junit.Assert.*
import org.junit.Test

class CaptionModeTest {
    private val cue = TvCaption.of("你好", "Hello").tagged("music", "情感电台 · Emotion")

    @Test fun languageSwitchKeepsTitle() {
        assertEquals("情感电台：", cue.title)
        assertEquals("你好  ·  Hello", cue.forMode(CaptionMode.INLINE).text)
        assertEquals("你好", cue.forMode(CaptionMode.CHINESE).text)
        assertEquals("Hello", cue.forMode(CaptionMode.ORIGINAL).text)
        assertEquals(cue, cue.forMode(CaptionMode.STACKED))
        for (mode in CaptionMode.values()) assertEquals(cue.title, cue.forMode(mode).title)
    }

    @Test fun labelsFollowSource() {
        val npc = cue.tagged("npc", "不使用节目名")
        val police = cue.tagged("police")
        assertEquals("路人：", npc.title)
        assertEquals("警方无线电：", police.title)
        assertNotEquals(npc.titleColor, police.titleColor)
        assertNotEquals(npc.titleColor, cue.titleColor)
        assertEquals("电台：", cue.tagged("radio").title)
        assertEquals("", TvCaption("").tagged("npc").title)
    }

    @Test fun missingOrRepeatedTranslationIsShownOnce() {
        val only = TvCaption.of("", "Hello")
        for (mode in CaptionMode.values()) assertEquals(only, only.forMode(mode))
        assertEquals("Hello", TvCaption("Hello", "Hello").forMode(CaptionMode.INLINE).text)
        assertEquals("a b", TvCaption("a\nb").forMode(CaptionMode.INLINE).text)
    }
}
