package com.gtaviradio.subtitles.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class TvAccessibilityAccessTest {
    private val full = "tv.app/tv.app.Subtitles"
    private val short = "tv.app/.Subtitles"
    private fun include(value: String?) = TvAccessibilityAccess.includeService(value, full, short)

    @Test fun handlesEmptySettings() {
        assertEquals(full, include(null))
        assertEquals(full, include(""))
    }

    @Test fun preservesOtherServicesAndDoesNotMatchPrefixes() {
        val others = "reader/.Voice:$full" + "Extra"
        assertEquals("$others:$full", include(others))
        assertEquals("$others:$full", include("$others:"))
    }

    @Test fun acceptsShortAndFullNamesWithoutDuplicates() {
        for (name in listOf(short, full)) {
            val existing = "reader/.Voice:$name:other/.Service"
            assertEquals(existing, include(existing))
        }
    }
}
