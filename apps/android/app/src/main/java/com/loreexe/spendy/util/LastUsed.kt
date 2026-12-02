package com.loreexe.spendy.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Fuso usato da Spendy per date e ore (come il web e il backend). */
val SpendyTimeZone: ZoneId = ZoneId.of("Europe/Rome")

private val hourMinuteFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ITALY)

private val italianShortMonths = listOf(
    "gen", "feb", "mar", "apr", "mag", "giu",
    "lug", "ago", "set", "ott", "nov", "dic",
)

/**
 * Ultimo utilizzo di un conto nel formato del «Mazzo vivo» (DC-128):
 * `Oggi, HH:MM`, `Ieri, HH:MM`, `d mmm, HH:MM` oppure `Mai`.
 *
 * Il server restituisce un timestamp ISO con offset; l'archivio locale salva
 * data e ora senza fuso. Entrambi vengono riportati in Europe/Rome prima del
 * confronto con il giorno corrente.
 */
fun formatLastUsedAt(
    value: String?,
    now: ZonedDateTime = ZonedDateTime.now(SpendyTimeZone),
): String {
    val text = value?.trim().orEmpty()
    if (text.isEmpty()) return "Mai"
    val instant = parseLastUsed(text) ?: return "Mai"
    val local = instant.withZoneSameInstant(SpendyTimeZone)
    val today = now.withZoneSameInstant(SpendyTimeZone).toLocalDate()
    val time = local.format(hourMinuteFormatter)
    return when (local.toLocalDate()) {
        today -> "Oggi, $time"
        today.minusDays(1) -> "Ieri, $time"
        else -> {
            val day = local.toLocalDate()
            val dayLabel = day.dayOfMonth.toString().padStart(2, '0')
            "$dayLabel ${italianShortMonths[day.monthValue - 1]}, $time"
        }
    }
}

/** Interpreta i formati ISO del server, dell'archivio locale e i timestamp completi. */
internal fun parseLastUsed(value: String): ZonedDateTime? {
    val text = value.trim()
    if (text.isEmpty()) return null
    return runCatching { OffsetDateTime.parse(text).atZoneSameInstant(SpendyTimeZone) }
        .getOrNull()
        ?: runCatching { LocalDateTime.parse(text).atZone(SpendyTimeZone) }
            .getOrNull()
        ?: runCatching { Instant.parse(text).atZone(SpendyTimeZone) }
            .getOrNull()
        ?: runCatching { LocalDate.parse(text).atStartOfDay(SpendyTimeZone) }
            .getOrNull()
}
