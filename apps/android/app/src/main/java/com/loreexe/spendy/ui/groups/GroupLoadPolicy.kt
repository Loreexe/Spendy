package com.loreexe.spendy.ui.groups

/**
 * Merge dei risultati parziali delle chiamate parallele dei gruppi
 * (AND-SYS-06): un errore non azzera i dati già presenti, viene registrato
 * per sezione e si mostra un avviso con possibilità di riprovare.
 */
object GroupLoadPolicy {
    fun <T> merge(
        previous: T,
        result: Result<T>,
        errors: MutableMap<String, String>,
        section: String,
        fallbackMessage: String,
    ): T = result.fold(
        onSuccess = { value ->
            errors.remove(section)
            value
        },
        onFailure = { error ->
            errors[section] = error.message?.takeIf(String::isNotBlank) ?: fallbackMessage
            previous
        },
    )

    fun summary(errors: Map<String, String>): String? {
        if (errors.isEmpty()) return null
        val sections = errors.keys.joinToString(", ")
        return "Aggiornamento parziale: $sections non aggiornati."
    }
}
