package com.loreexe.spendy.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormParsersTest {
    @Test
    fun parsesMoneyFormatsWithoutSilentZero() {
        assertEquals(123456L, FormParsers.parseMoneyCentsOrNull("1234,56"))
        assertEquals(123456L, FormParsers.parseMoneyCentsOrNull("1.234,56"))
        assertEquals(1234L, FormParsers.parseMoneyCentsOrNull("12.34"))
        assertNull(FormParsers.parseMoneyCentsOrNull(""))
        assertNull(FormParsers.parseMoneyCentsOrNull("abc"))
        assertNull(FormParsers.parseMoneyCentsOrNull("12,3,4"))
        assertNull(FormParsers.parsePositiveMoneyCents("0"))
        assertNull(FormParsers.parsePositiveMoneyCents("-5"))
        assertEquals(0L, FormParsers.parseNonNegativeMoneyCents("0"))
    }

    @Test
    fun decimalAndIntegerValidation() {
        assertEquals("1.5", FormParsers.normalizePositiveDecimal("1,50"))
        assertNull(FormParsers.parsePositiveDecimal("0"))
        assertNull(FormParsers.parsePositiveDecimal("1.2.3"))
        assertEquals(3, FormParsers.parsePositiveInt("3"))
        assertNull(FormParsers.parsePositiveInt("0"))
        assertNull(FormParsers.parsePositiveInt("1.5"))
        assertEquals(0, FormParsers.parseNonNegativeInt("0"))
    }

    @Test
    fun isoDateRequiresRealCalendarDate() {
        assertTrue(FormParsers.isValidIsoDate("2026-12-14"))
        assertFalse(FormParsers.isValidIsoDate("2026-02-30"))
        assertFalse(FormParsers.isValidIsoDate("14/12/2026"))
    }

    @Test
    fun prefillDecimalBlanksZeroValues() {
        assertEquals("", FormParsers.decimalFieldValue("0.00000000"))
        assertEquals("2.5", FormParsers.decimalFieldValue("2.50000000"))
        assertEquals("8.00", FormParsers.formatMoneyInput(800))
    }
}
