package com.loreexe.spendy.ui.pairing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PairingExpiryTest {
    @Test
    fun parsesUtcAndOffsetExpiry() {
        val z = PairingExpiry.parseExpiresAtMillis("2026-12-14T10:00:00Z")
        val offset = PairingExpiry.parseExpiresAtMillis("2026-12-14T12:00:00+02:00")
        assertTrue(z != null)
        assertTrue(offset != null)
        assertTrue(z == offset)
    }

    @Test
    fun expiryBoundaryAndInvalidValue() {
        val expires = "2026-12-14T10:00:00Z"
        val at = Instant.parse(expires).toEpochMilli()
        assertFalse(PairingExpiry.isExpired(expires, at - 1))
        assertTrue(PairingExpiry.isExpired(expires, at))
        assertTrue(PairingExpiry.isExpired(expires, at + 1))
        assertFalse(PairingExpiry.isExpired(null, at))
        assertNull(PairingExpiry.parseExpiresAtMillis("not-a-date"))
    }
}
