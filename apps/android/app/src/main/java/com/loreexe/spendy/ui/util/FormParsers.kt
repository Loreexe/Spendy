package com.loreexe.spendy.ui.util

import com.loreexe.spendy.data.model.AccountData
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Locale

/**
 * Parser e validazioni dei form Android.
 *
 * I repository usano [com.loreexe.spendy.util.parseMoneyToCents], che per
 * compatibilità con i dati del server restituisce 0 sui valori non validi.
 * Nei form non possiamo distinguere «vuoto» da «scritto male» con quel
 * fallback: qui i metodi restituiscono `null` sui valori non validi, così
 * l'interfaccia può mostrare l'errore e disabilitare il salvataggio.
 */
object FormParsers {
    private val moneyPattern = Regex("""^[+-]?(?:\d+|\d{1,3}(?:\.\d{3})+)(?:[.,]\d+)?$""")
    private val decimalPattern = Regex("""^[+-]?\d+(?:[.,]\d+)?$""")
    private val isoDatePattern = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val positiveIntPattern = Regex("""^\d+$""")

    /** Importo in centesimi; `null` se vuoto o non numerico. */
    fun parseMoneyCentsOrNull(value: String?): Long? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty() || !moneyPattern.matches(raw)) return null
        return try {
            val normalized = if (raw.contains(",")) {
                raw.replace(".", "").replace(",", ".")
            } else {
                raw
            }
            BigDecimal(normalized)
                .setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact()
        } catch (_: ArithmeticException) {
            null
        } catch (_: NumberFormatException) {
            null
        }
    }

    fun parsePositiveMoneyCents(value: String?): Long? =
        parseMoneyCentsOrNull(value)?.takeIf { it > 0L }

    fun parseNonNegativeMoneyCents(value: String?): Long? =
        parseMoneyCentsOrNull(value)?.takeIf { it >= 0L }

    /** Decimale generico (quantità, prezzo unitario): `null` se non valido. */
    fun parseDecimalOrNull(value: String?): BigDecimal? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty() || !decimalPattern.matches(raw)) return null
        return try {
            BigDecimal(raw.replace(",", "."))
        } catch (_: NumberFormatException) {
            null
        }
    }

    fun parsePositiveDecimal(value: String?): BigDecimal? =
        parseDecimalOrNull(value)?.takeIf { it > BigDecimal.ZERO }

    /** Numero intero >= 0 (intervallo, preavviso). */
    fun parseNonNegativeInt(value: String?): Int? {
        val raw = value?.trim().orEmpty()
        if (!positiveIntPattern.matches(raw)) return null
        return raw.toIntOrNull()
    }

    fun parsePositiveInt(value: String?): Int? =
        parseNonNegativeInt(value)?.takeIf { it > 0 }

    fun isValidIsoDate(value: String?): Boolean {
        val raw = value?.trim().orEmpty()
        if (!isoDatePattern.matches(raw)) return false
        return try {
            LocalDate.parse(raw)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Decimale positivo normalizzato per l'API (`1,5` → `1.5`, zeri finali rimossi). */
    fun normalizePositiveDecimal(value: String?): String? =
        parsePositiveDecimal(value)?.stripTrailingZeros()?.toPlainString()

    fun formatMoneyInput(cents: Long): String =
        String.format(Locale.US, "%.2f", cents / 100.0)

    /** Normalizza un decimale letto dal server per precompilare un campo. */
    fun decimalFieldValue(value: String?): String {
        val number = runCatching { value?.trim()?.let(::BigDecimal) }.getOrNull() ?: return ""
        return if (number > BigDecimal.ZERO) number.stripTrailingZeros().toPlainString() else ""
    }

    fun isActiveAccount(account: AccountData): Boolean = !account.archived

    fun activeAccounts(accounts: List<AccountData>): List<AccountData> =
        accounts.filter(::isActiveAccount)
}
