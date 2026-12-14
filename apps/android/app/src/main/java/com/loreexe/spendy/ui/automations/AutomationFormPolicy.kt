package com.loreexe.spendy.ui.automations

import com.loreexe.spendy.data.model.AutomationData
import com.loreexe.spendy.data.model.NewAutomation
import com.loreexe.spendy.ui.util.FormParsers

/** Validazione del form Automazioni (AND-FIN-08). */
object AutomationFormPolicy {
    val intervalUnits = listOf("day", "week", "month", "year")

    data class Input(
        val kind: String,
        val sourceAccountUuid: String,
        val activeAccountUuids: Set<String>,
        val savingsUuid: String,
        val savingsUuids: Set<String>,
        val amount: String,
        val intervalCount: String,
        val intervalUnit: String,
        val nextRunOn: String,
        val advanceDays: String,
        val description: String,
        val editingAnchorDay: Int?,
        val status: String,
    )

    fun validate(input: Input): String? {
        if (input.kind != "expense" && input.kind != "transfer") {
            return "Tipo di automazione non valido."
        }
        if (input.sourceAccountUuid.isBlank() ||
            input.sourceAccountUuid !in input.activeAccountUuids
        ) {
            return "Scegli un conto di partenza attivo."
        }
        if (input.kind == "transfer") {
            if (input.savingsUuid.isBlank() || input.savingsUuid !in input.savingsUuids) {
                return "Scegli il salvadanaio di destinazione."
            }
        }
        if (FormParsers.parsePositiveMoneyCents(input.amount) == null) {
            return "Importo non valido: indica un importo maggiore di zero."
        }
        if (FormParsers.parsePositiveInt(input.intervalCount) == null) {
            return "Intervallo non valido: indica un numero intero maggiore di zero."
        }
        if (input.intervalUnit !in intervalUnits) {
            return "Unità dell'intervallo non valida."
        }
        if (!FormParsers.isValidIsoDate(input.nextRunOn)) {
            return "Data di esecuzione non valida: usa il formato AAAA-MM-GG."
        }
        if (FormParsers.parseNonNegativeInt(input.advanceDays) == null) {
            return "Preavviso non valido: indica un numero intero maggiore o uguale a zero."
        }
        return null
    }

    fun anchorDay(editing: AutomationData?): Int = editing?.anchorDay ?: 1

    fun build(input: Input): NewAutomation? {
        if (validate(input) != null) return null
        val kind = input.kind
        return NewAutomation(
            kind = kind,
            savingsUuid = if (kind == "transfer") input.savingsUuid.trim() else null,
            sourceAccountUuid = input.sourceAccountUuid.trim(),
            amountCents = FormParsers.parsePositiveMoneyCents(input.amount) ?: return null,
            description = input.description.trim(),
            intervalCount = FormParsers.parsePositiveInt(input.intervalCount) ?: return null,
            intervalUnit = input.intervalUnit,
            anchorDay = input.editingAnchorDay ?: 1,
            advanceNoticeDays = FormParsers.parseNonNegativeInt(input.advanceDays) ?: return null,
            nextRunOn = input.nextRunOn.trim(),
            status = input.status,
        )
    }
}
