package com.gtaviradio.subtitles.tv

import com.gtaviradio.subtitles.tv.LocalAdbDiscovery.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAdbDiscoveryTest {
    private val result = LocalAdbDiscovery.Result()

    @Test fun prefersAdvertisedLocalTcpAndDeduplicatesDefault() {
        result.accept(Kind.TCP, 38123, local = true)
        assertEquals(listOf(38123, 5555), result.candidates())
        result.accept(Kind.TCP, 5555, local = true)
        assertEquals(listOf(5555), result.candidates())
    }

    @Test fun ignoresOtherDevicesAndInvalidPorts() {
        for (kind in Kind.values()) result.accept(kind, 38123, local = false)
        for (port in listOf(-1, 0, 65536)) result.accept(Kind.TCP, port, local = true)
        assertEquals(listOf(5555), result.candidates())
        assertFalse(result.wireless)
    }

    @Test fun neverUsesWirelessPortsForLegacyAdb() {
        result.accept(Kind.PAIRING, 37123, local = true)
        result.accept(Kind.TLS, 39123, local = true)
        assertTrue(result.wireless)
        assertEquals(listOf(5555), result.candidates())
        result.accept(Kind.TLS, 5555, local = true)
        assertTrue(result.candidates().isEmpty())
    }
}
