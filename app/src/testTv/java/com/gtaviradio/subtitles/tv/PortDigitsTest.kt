package com.gtaviradio.subtitles.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class PortDigitsTest {
    @Test fun changingOneDigitWrapsWithoutCarry() {
        val digits = PortDigits()
        digits.reset(5555)
        digits.step(-1)
        assertEquals(95555, digits.value)
        digits.step(1)
        assertEquals(5555, digits.value)
        digits.move(5)
        digits.step(-1)
        assertEquals(5554, digits.value)
    }

    @Test fun numberKeysReplacePresetAndResetDiscardsChanges() {
        val digits = PortDigits()
        for (digit in listOf(6, 5, 5, 3, 5)) digits.type(digit)
        assertEquals(65535, digits.value)
        digits.type(9)
        assertEquals(9, digits.value)
        digits.reset(5555)
        assertEquals(5555, digits.value)
        assertEquals(0, digits.cursor)
    }
}
