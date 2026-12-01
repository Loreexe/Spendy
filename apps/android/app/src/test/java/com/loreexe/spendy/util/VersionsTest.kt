package com.loreexe.spendy.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    @Test
    fun parsesTagsWithAndWithoutPrefix() {
        assertTrue(Versions.parse("v0.9.3") != null)
        assertTrue(Versions.parse("0.9.3") != null)
        assertTrue(Versions.parse("1.10.0") != null)
    }

    @Test
    fun rejectsMalformedVersions() {
        assertNull(Versions.parse(""))
        assertNull(Versions.parse("0.9"))
        assertNull(Versions.parse("v0.9.3-beta"))
        assertNull(Versions.parse("abc"))
    }

    @Test
    fun comparesVersionsNumerically() {
        assertTrue(Versions.isNewer("0.9.3", "v0.9.4"))
        assertTrue(Versions.isNewer("0.9.3", "0.10.0"))
        assertTrue(Versions.isNewer("0.9.3", "1.0.0"))
        assertFalse(Versions.isNewer("0.9.3", "0.9.3"))
        assertFalse(Versions.isNewer("0.9.4", "0.9.3"))
    }

    @Test
    fun malformedCurrentVersionDoesNotPrompt() {
        assertFalse(Versions.isNewer("dev", "1.0.0"))
    }
}
