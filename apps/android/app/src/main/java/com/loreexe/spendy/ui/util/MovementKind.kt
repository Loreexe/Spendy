package com.loreexe.spendy.ui.util

/** Etichetta leggibile per il tipo di movimento, senza mostrare il codice API. */
fun movementKindLabel(kind: String): String = when (kind) {
    "income" -> "Entrata"
    "expense" -> "Spesa"
    "transfer" -> "Trasferimento"
    "investment_buy" -> "Acquisto investimento"
    "investment_sell" -> "Vendita investimento"
    "investment_dividend" -> "Dividendo"
    "opening" -> "Saldo iniziale"
    else -> kind.ifBlank { "Movimento" }
}
