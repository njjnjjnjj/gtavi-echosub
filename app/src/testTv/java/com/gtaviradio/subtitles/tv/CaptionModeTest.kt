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

    @Test fun stationBrandingResolvesVerifiedLogosAndFallbacks() {
        val flash = TvCaption.of("测试", "Test").tagged("radio", "Flash FM")
            .withMeta("", "Flash FM", "banter", "Flash FM")
        val flashInfo = StationBranding.resolve(flash)
        assertEquals("Flash FM", flashInfo.title)
        assertEquals("电台", flashInfo.subtitle)
        assertEquals("flash_fm.webp", flashInfo.iconAsset)

        val vcrr = TvCaption.of("测试", "Test").tagged("radio", "Vice City Rap Radio")
            .withMeta("", "Vice City Rap Radio", "speech", "Vice City Rap Radio")
        assertEquals("vcrr.webp", StationBranding.resolve(vcrr).iconAsset)

        val podcast = TvCaption.of("测试", "Test").tagged("radio", "国王饮酒游戏")
            .withMeta("国王饮酒游戏", "Drunk Kings", "podcast", "Drunk Kings · #403")
        val podcastInfo = StationBranding.resolve(podcast)
        assertEquals("国王饮酒游戏", podcastInfo.title)
        assertEquals("Drunk Kings", podcastInfo.subtitle)
        assertNull(podcastInfo.iconAsset)
        assertEquals(StreamFallbackIcon.PODCAST, podcastInfo.fallbackIcon)

        val music = TvCaption.of("歌词", "Lyrics").tagged("music", "♪ Wild Heart")
            .withMeta("♪ Wild Heart", "STEVIE NICKS / FLEETWOOD MAC", "music", "Wild Heart — STEVIE NICKS / FLEETWOOD MAC")
        val musicInfo = StationBranding.resolve(music)
        assertEquals("Wild Heart", musicInfo.title)
        assertEquals("STEVIE NICKS / FLEETWOOD MAC", musicInfo.subtitle)
        assertNull(musicInfo.iconAsset)
        assertEquals(StreamFallbackIcon.MUSIC, musicInfo.fallbackIcon)

        val news = TvCaption.of("新闻", "News").tagged("radio", "")
            .withMeta("", "", "news", "Weazel News")
        val newsInfo = StationBranding.resolve(news)
        assertEquals("广播新闻", newsInfo.title)
        assertEquals("", newsInfo.subtitle)
        assertNull(newsInfo.iconAsset)
        assertEquals(StreamFallbackIcon.RADIO, newsInfo.fallbackIcon)
    }

    @Test fun allVerifiedStationLogoAssetsExist() {
        val dir = java.io.File("src/tv/assets/station_icons")
        assertTrue("station_icons dir missing: ${dir.absolutePath}", dir.isDirectory)
        val assets = StationBranding.allVerifiedAssets()
        assertEquals(22, assets.size)
        for ((station, file) in assets) {
            val f = java.io.File(dir, file)
            assertTrue("Missing asset for $station: ${f.absolutePath}", f.isFile && f.length() > 500L)
        }
        val mapFile = java.io.File(dir, "song_station_map.json")
        assertTrue("song_station_map.json missing", mapFile.isFile && mapFile.length() > 10_000L)
        val text = mapFile.readText()
        assertTrue(text.contains("Kuku-Cha Ku-Cha"))
        assertTrue(text.contains("Radio La Ola"))
    }

    @Test fun musicMappedToStationUsesStationLogo() {
        StationBranding.setSongStationMapForTest(
            mapOf("Kuku-Cha Ku-Cha — HANSEL Y RAUL" to "Radio La Ola")
        )
        try {
            val song = TvCaption.of("歌词", "Lyrics").tagged("music", "♪ Kuku-Cha Ku-Cha")
                .withMeta("♪ Kuku-Cha Ku-Cha", "HANSEL Y RAUL", "music", "Kuku-Cha Ku-Cha — HANSEL Y RAUL")
            val info = StationBranding.resolve(song)
            assertEquals("Kuku-Cha Ku-Cha", info.title)
            assertEquals("Radio La Ola", info.subtitle)
            assertEquals("la_ola.webp", info.iconAsset)

            val generic = StationBranding.resolve(song, matchMusicToStation = false)
            assertEquals("Kuku-Cha Ku-Cha", generic.title)
            assertEquals("HANSEL Y RAUL", generic.subtitle)
            assertNull(generic.iconAsset)
            assertEquals(StreamFallbackIcon.MUSIC, generic.fallbackIcon)
        } finally {
            StationBranding.setSongStationMapForTest(null)
        }
    }
}
