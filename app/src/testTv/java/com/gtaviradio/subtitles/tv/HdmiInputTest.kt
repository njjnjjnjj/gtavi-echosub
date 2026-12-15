package com.gtaviradio.subtitles.tv

import org.junit.Assert.*
import org.junit.Test

class HdmiInputTest {
    @Test fun selectsOnlyVerifiedPorts() {
        val mi = HdmiInput.detect("xiaomi", "alita", "MiTV-MFTP0", 28)!!
        assertTrue(mi.accessibility)
        assertEquals(25, mi.sourceId)
        assertEquals(3, mi.port)
        val redmi = HdmiInput.detect("Xiaomi", "beekeeper", "MiTV-MFFU1", 34)!!
        assertFalse(redmi.accessibility)
        assertEquals(24, redmi.sourceId)
        assertNull(HdmiInput.detect("xiaomi", "alita", "MiTV-MFTP0", 34))
        assertNull(HdmiInput.detect("Other", "alita", "MiTV-MFTP0", 28))
    }

    @Test fun subtitleFallback() {
        assertEquals(TvCaption("Hello"), TvCaption.of("", "Hello"))
        assertEquals(TvCaption("你好"), TvCaption.of("你好", "你好"))
        assertEquals(TvCaption("你好", "Hello"), TvCaption.of("你好", "Hello"))
    }
}
