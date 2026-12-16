package com.gtaviradio.subtitles.tv

import org.junit.Assert.*
import org.junit.Test

class HdmiInputTest {
    @Test fun recognizesKnownFirmwareDefaults() {
        val mi = HdmiInput.detect("xiaomi", "alita", "MiTV-MFTP0", 28)!!
        assertEquals(25, mi.sourceId)
        assertEquals(3, mi.port)
        val redmi = HdmiInput.detect("Xiaomi", "beekeeper", "MiTV-MFFU1", 34)!!
        assertEquals(2, redmi.port)
        assertEquals(24, redmi.sourceId)
        assertNull(HdmiInput.detect("xiaomi", "alita", "MiTV-MFTP0", 34))
        assertNull(HdmiInput.detect("Other", "alita", "MiTV-MFTP0", 28))
    }

    @Test fun prioritizesLiveInputsUnlessExplicitlySelected() {
        val first = HdmiInput(1, 23, "input1", android.media.tv.TvInputManager.INPUT_STATE_DISCONNECTED)
        val second = HdmiInput(2, 24, "input2", android.media.tv.TvInputManager.INPUT_STATE_CONNECTED)
        val third = HdmiInput(3, 25, "input3", android.media.tv.TvInputManager.INPUT_STATE_CONNECTED)
        val inputs = listOf(first, second, third)
        assertEquals(second, HdmiInput.preferred(inputs, null, 23, 1))
        assertEquals(third, HdmiInput.preferred(inputs, null, 25, 1))
        assertEquals(second, HdmiInput.preferred(inputs, second.key, 25, 1))
        assertEquals(first, HdmiInput.preferred(inputs, first.key, 25, 1))
        assertNull(HdmiInput.preferred(emptyList(), null, null, null))
        assertEquals(2, HdmiInput.number("HDMI 2 (ARC)"))
        assertNull(HdmiInput.number("HDMI 0"))
        val generic = second.copy(sourceId = null)
        assertTrue(generic.canUseSharedRoute(listOf(first, generic)))
        assertFalse(generic.canUseSharedRoute(listOf(generic, third)))
    }

    @Test fun subtitleFallback() {
        assertEquals(TvCaption("Hello"), TvCaption.of("", "Hello"))
        assertEquals(TvCaption("你好"), TvCaption.of("你好", "你好"))
        assertEquals(TvCaption("你好", "Hello"), TvCaption.of("你好", "Hello"))
    }
}
