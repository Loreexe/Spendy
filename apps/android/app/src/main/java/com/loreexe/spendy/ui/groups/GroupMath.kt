package com.loreexe.spendy.ui.groups

import java.util.Locale

/**
 * Ripartizione equalitaria usata dalle spese di gruppo.
 *
 * La quota dei partecipanti è troncata ai centesimi; il resto resta a carico
 * del pagatore, così la somma delle quote non supera mai l'importo.
 */
data class GroupEqualSplit(
    val shareCents: Long,
    val payerCents: Long,
)

fun equalGroupSplit(amountCents: Long, participantCount: Int): GroupEqualSplit {
    if (amountCents <= 0L) return GroupEqualSplit(0L, 0L)
    if (participantCount <= 0) return GroupEqualSplit(0L, amountCents)
    val share = amountCents / (participantCount + 1)
    return GroupEqualSplit(
        shareCents = share,
        payerCents = amountCents - share * participantCount,
    )
}

/** Importo in euro con punto decimale, come richiesto dall'API. */
fun groupMoney(cents: Long): String =
    String.format(Locale.US, "%.2f", cents / 100.0)
