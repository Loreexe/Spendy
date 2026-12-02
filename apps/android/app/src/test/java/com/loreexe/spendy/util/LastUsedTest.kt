package com.loreexe.spendy.util

import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class LastUsedTest {
    private val now = ZonedDateTime.of(2026, 12, 2, 12, 0, 0, 0, SpendyTimeZone)

    @Test
    fun formatsTodayAndYesterdayInRome() {
        assertEquals(
            "Oggi, 08:12",
            formatLastUsedAt("2026-12-02T08:12:00+01:00", now),
        )
        assertEquals(
            "Ieri, 18:06",
            formatLastUsedAt("2026-12-01T18:06:00+01:00", now),
        )
    }

    @Test
    fun formatsOlderDatesWithItalianMonth() {
        assertEquals(
            "12 nov, 09:31",
            formatLastUsedAt("2026-11-12T09:31:00+01:00", now),
        )
        assertEquals(
            "07 nov, 11:53",
            formatLastUsedAt("2026-11-07T11:53:00+01:00", now),
        )
    }

    @Test
    fun acceptsLocalArchiveDateTimeAndConvertsUtc() {
        assertEquals(
            "Ieri, 18:06",
            formatLastUsedAt("2026-12-01T18:06", now),
        )
        // 00:30 UTC del 2 dicembre è già l'1:30 a Roma.
        assertEquals(
            "Oggi, 01:30",
            formatLastUsedAt("2026-12-02T00:30:00Z", now),
        )
    }

    @Test
    fun missingOrInvalidValueIsMai() {
        assertEquals("Mai", formatLastUsedAt(null, now))
        assertEquals("Mai", formatLastUsedAt("", now))
        assertEquals("Mai", formatLastUsedAt("non una data", now))
    }

    @Test
    fun parserAcceptsServerAndLocalFormats() {
        assertNotNull(parseLastUsed("2026-12-02T08:12:00+01:00"))
        assertNotNull(parseLastUsed("2026-12-02T08:12:00"))
    }
}
