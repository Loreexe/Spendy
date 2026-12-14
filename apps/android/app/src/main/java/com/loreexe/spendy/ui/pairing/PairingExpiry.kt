package com.loreexe.spendy.ui.pairing

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Scadenza del QR di associazione (AND-SYS-10). */
object PairingExpiry {
    fun parseExpiresAtMillis(raw: String?): Long? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching {
                LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull()
    }

    fun isExpired(expiresAt: String?, nowMillis: Long): Boolean {
        val expires = parseExpiresAtMillis(expiresAt) ?: return false
        return nowMillis >= expires
    }
}
