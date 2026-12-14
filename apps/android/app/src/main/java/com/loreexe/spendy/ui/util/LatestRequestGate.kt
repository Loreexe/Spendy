package com.loreexe.spendy.ui.util

/**
 * Cancello per richieste asincrone: solo l'ultima richiesta avviata può
 * applicare la propria risposta allo stato UI (AND-FIN-03, AND-FIN-09).
 */
class LatestRequestGate {
    private var current: Long = 0L

    fun begin(): Long {
        current += 1
        return current
    }

    /** Invalida tutte le richieste in corso (chiusura dialog, nuova apertura). */
    fun invalidate() {
        current += 1
    }

    fun isCurrent(token: Long): Boolean = token == current

    fun current(): Long = current
}
