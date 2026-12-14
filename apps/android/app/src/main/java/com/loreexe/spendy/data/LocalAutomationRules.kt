package com.loreexe.spendy.data

import com.loreexe.spendy.data.local.LocalAccountEntity
import com.loreexe.spendy.data.local.LocalSavingsEntity
import com.loreexe.spendy.data.model.NewAutomation
import java.time.LocalDate
import java.time.YearMonth

/**
 * Calcola la prossima occorrenza di un'automazione rispettando l'anchor day
 * (stesso comportamento del backend): 31/01 con anchor 31 diventa 28/02 e
 * poi di nuovo 31/03, non 28/03.
 */
internal fun advanceDate(date: String, count: Int, unit: String, anchorDay: Int): String {
    val base = LocalDate.parse(date)
    val anchor = anchorDay.coerceIn(1, 31)
    return when (unit) {
        "day" -> base.plusDays(count.toLong())
        "week" -> base.plusWeeks(count.toLong())
        "year" -> {
            val target = YearMonth.from(base).plusMonths(12L * count)
            target.atDay(minOf(anchor, target.lengthOfMonth()))
        }
        else -> {
            val target = YearMonth.from(base).plusMonths(count.toLong())
            target.atDay(minOf(anchor, target.lengthOfMonth()))
        }
    }.toString()
}

internal fun validateAutomationInput(
    automation: NewAutomation,
    accounts: List<LocalAccountEntity>,
    savings: List<LocalSavingsEntity>,
): LocalDate {
    require(automation.amountCents > 0) { "L'importo dell'automazione deve essere maggiore di zero." }
    require(automation.intervalCount in 1..999) {
        "L'intervallo dell'automazione deve essere compreso tra 1 e 999."
    }
    require(automation.intervalUnit in setOf("day", "week", "month", "year")) {
        "Unità dell'intervallo non valida."
    }
    require(automation.advanceNoticeDays in 0..30) {
        "Il preavviso deve essere compreso tra 0 e 30 giorni."
    }
    require(automation.status in setOf("active", "paused")) {
        "Stato dell'automazione non valido."
    }
    val nextRun = runCatching { LocalDate.parse(automation.nextRunOn) }.getOrElse {
        throw IllegalArgumentException("La data della prossima esecuzione non è valida.")
    }
    val source = accounts.firstOrNull { it.uuid == automation.sourceAccountUuid }
        ?: error("Il conto di partenza dell'automazione non esiste.")
    if (source.archived) error("Il conto di partenza dell'automazione è archiviato.")
    when (automation.kind) {
        "expense" -> {
            if (!automation.savingsUuid.isNullOrBlank()) {
                error("Una spesa ricorrente non può usare un salvadanaio.")
            }
            if (automation.description.isBlank()) {
                error("Indica la descrizione della spesa ricorrente.")
            }
        }
        "transfer" -> {
            val target = automation.savingsUuid
                ?.takeIf { it.isNotBlank() }
                ?.let { uuid -> savings.firstOrNull { it.uuid == uuid } }
                ?: error("Indica il salvadanaio di destinazione del versamento.")
            if (target.deletedAt != null) {
                error("Il salvadanaio di destinazione è nel cestino.")
            }
        }
        else -> error("Tipo di automazione non valido.")
    }
    return nextRun
}
