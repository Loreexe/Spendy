package com.loreexe.spendy.ui.investments

import com.loreexe.spendy.data.model.NewInvestmentOperation
import com.loreexe.spendy.data.model.NewInvestmentPosition
import com.loreexe.spendy.ui.util.FormParsers

/**
 * Validazione e normalizzazione dei form Investimenti (AND-FIN-07).
 * Restituisce messaggi leggibili; nessun valore invalido diventa 0 silenzioso.
 */
object InvestmentFormPolicy {
    data class OperationInput(
        val kind: String,
        val date: String,
        val quantity: String,
        val unitPrice: String,
        val total: String,
        val commission: String,
        val amount: String,
        val description: String,
    )

    data class PositionInput(
        val name: String,
        val identifier: String,
        val currentPrice: String,
        val quantity: String,
        val unitPrice: String,
        val total: String,
        val openingDate: String,
    )

    fun prefillTotal(grossCents: Long?): String =
        grossCents?.takeIf { it > 0L }?.let(FormParsers::formatMoneyInput).orEmpty()

    fun prefillDecimal(value: String?): String = FormParsers.decimalFieldValue(value)

    fun validateOperation(input: OperationInput): String? {
        if (!FormParsers.isValidIsoDate(input.date)) {
            return "Data non valida: usa il formato AAAA-MM-GG."
        }
        if (input.kind == "dividend") {
            if (FormParsers.parsePositiveMoneyCents(input.amount) == null) {
                return "Indica un importo valido maggiore di zero."
            }
            return null
        }
        val quantity = input.quantity.trim()
        val unitPrice = input.unitPrice.trim()
        val total = input.total.trim()
        val provided = listOf(quantity, unitPrice, total).count { it.isNotEmpty() }
        if (provided < 2) {
            return "Indica due valori su tre tra quantità, prezzo e controvalore."
        }
        if (quantity.isNotEmpty() && FormParsers.parsePositiveDecimal(quantity) == null) {
            return "Quantità non valida: indica un numero maggiore di zero."
        }
        if (unitPrice.isNotEmpty() && FormParsers.parsePositiveDecimal(unitPrice) == null) {
            return "Prezzo unitario non valido: indica un numero maggiore di zero."
        }
        if (total.isNotEmpty() && FormParsers.parsePositiveMoneyCents(total) == null) {
            return "Controvalore non valido: indica un importo maggiore di zero."
        }
        if (input.kind != "opening" && input.commission.trim().isNotEmpty() &&
            FormParsers.parseNonNegativeMoneyCents(input.commission) == null
        ) {
            return "Commissione non valida: indica un importo maggiore o uguale a zero."
        }
        return null
    }

    fun buildOperation(input: OperationInput): NewInvestmentOperation? {
        if (validateOperation(input) != null) return null
        if (input.kind == "dividend") {
            return NewInvestmentOperation(
                kind = input.kind,
                date = input.date.trim(),
                quantity = null,
                unitPrice = null,
                totalCents = null,
                commissionCents = null,
                amountCents = FormParsers.parsePositiveMoneyCents(input.amount),
                description = input.description.trim(),
            )
        }
        val commissionCents = when {
            input.kind == "opening" -> null
            input.commission.trim().isEmpty() -> 0L
            else -> FormParsers.parseNonNegativeMoneyCents(input.commission)
        }
        return NewInvestmentOperation(
            kind = input.kind,
            date = input.date.trim(),
            quantity = FormParsers.normalizePositiveDecimal(input.quantity),
            unitPrice = FormParsers.normalizePositiveDecimal(input.unitPrice),
            totalCents = FormParsers.parsePositiveMoneyCents(input.total),
            commissionCents = commissionCents,
            amountCents = null,
            description = input.description.trim(),
        )
    }

    fun validatePosition(input: PositionInput): String? {
        if (input.name.isBlank()) return "Indica il nome della posizione."
        if (input.currentPrice.trim().isNotEmpty() &&
            FormParsers.parsePositiveDecimal(input.currentPrice) == null
        ) {
            return "Prezzo corrente non valido: indica un numero maggiore di zero."
        }
        val quantity = input.quantity.trim()
        val unitPrice = input.unitPrice.trim()
        val total = input.total.trim()
        val provided = listOf(quantity, unitPrice, total).count { it.isNotEmpty() }
        if (provided == 0) return null
        if (provided < 2) {
            return "Per l'apertura indica due valori su tre (quantità, prezzo, controvalore) oppure nessuno."
        }
        if (quantity.isNotEmpty() && FormParsers.parsePositiveDecimal(quantity) == null) {
            return "Quantità di apertura non valida: indica un numero maggiore di zero."
        }
        if (unitPrice.isNotEmpty() && FormParsers.parsePositiveDecimal(unitPrice) == null) {
            return "Prezzo di apertura non valido: indica un numero maggiore di zero."
        }
        if (total.isNotEmpty() && FormParsers.parsePositiveMoneyCents(total) == null) {
            return "Controvalore di apertura non valido: indica un importo maggiore di zero."
        }
        if (!FormParsers.isValidIsoDate(input.openingDate)) {
            return "Data di apertura non valida."
        }
        return null
    }

    fun buildPosition(input: PositionInput): NewInvestmentPosition? {
        if (validatePosition(input) != null) return null
        val hasOpening = listOf(input.quantity, input.unitPrice, input.total)
            .any { it.trim().isNotEmpty() }
        return NewInvestmentPosition(
            name = input.name.trim(),
            category = "other",
            identifier = input.identifier.trim(),
            currentPrice = FormParsers.normalizePositiveDecimal(input.currentPrice),
            openingQuantity = if (hasOpening) {
                FormParsers.normalizePositiveDecimal(input.quantity)
            } else {
                null
            },
            openingUnitPrice = if (hasOpening) {
                FormParsers.normalizePositiveDecimal(input.unitPrice)
            } else {
                null
            },
            openingTotalCents = if (hasOpening) {
                FormParsers.parsePositiveMoneyCents(input.total)
            } else {
                null
            },
            openingDate = input.openingDate.trim(),
        )
    }
}
