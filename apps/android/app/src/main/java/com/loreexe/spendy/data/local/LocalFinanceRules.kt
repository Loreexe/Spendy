package com.loreexe.spendy.data.local

import java.time.LocalDate
import java.util.Locale

/**
 * Regole comuni di integrità dei saldi locali (DC-069).
 *
 * Le stesse regole valgono per movimenti, trasferimenti, salvadanai,
 * automazioni, import CSV e archivi: nessuna operazione deve rendere negativo
 * il saldo storico di un conto o di un salvadanaio. Un contenitore già
 * negativo per dati legacy può essere corretto finché il minimo storico non
 * peggiora (come il backend).
 */
internal object LocalFinanceRules {
    private fun add(map: MutableMap<String, Long>, uuid: String?, delta: Long) {
        if (uuid != null && delta != 0L) {
            map[uuid] = (map[uuid] ?: 0L) + delta
        }
    }

    private fun accountDeltas(transaction: LocalTransactionEntity): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        when (transaction.kind) {
            "income" -> add(result, transaction.accountUuid, transaction.amountCents)
            "expense" -> add(result, transaction.accountUuid, -transaction.amountCents)
            "transfer" -> {
                add(result, transaction.fromAccountUuid, -transaction.amountCents)
                add(result, transaction.toAccountUuid, transaction.amountCents)
            }
        }
        return result
    }

    private fun savingsDeltas(transaction: LocalTransactionEntity): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        when (transaction.kind) {
            "transfer" -> {
                add(result, transaction.fromSavingsUuid, -transaction.amountCents)
                add(result, transaction.toSavingsUuid, transaction.amountCents)
            }
            "expense" -> add(result, transaction.savingsUuid, -transaction.amountCents)
            "income" -> add(result, transaction.savingsUuid, transaction.amountCents)
        }
        return result
    }

    private fun dailyPoints(
        transactions: List<LocalTransactionEntity>,
        deltas: (LocalTransactionEntity) -> Map<String, Long>,
    ): Map<String, Map<LocalDate, Long>> {
        val points = mutableMapOf<String, MutableMap<LocalDate, Long>>()
        transactions.forEach { transaction ->
            val day = runCatching { LocalDate.parse(transaction.date) }.getOrNull()
                ?: return@forEach
            deltas(transaction).forEach { (uuid, delta) ->
                val byDay = points.getOrPut(uuid) { mutableMapOf() }
                byDay[day] = (byDay[day] ?: 0L) + delta
            }
        }
        return points
    }

    private fun runningMinimum(initial: Long, points: Map<LocalDate, Long>): Long {
        var running = initial
        var minimum = initial
        points.toSortedMap().values.forEach { delta ->
            running += delta
            if (running < minimum) minimum = running
        }
        return minimum
    }

    private fun firstBelow(
        initial: Long,
        points: Map<LocalDate, Long>,
        floor: Long,
    ): Pair<LocalDate?, Long> {
        var running = initial
        if (running < floor) return null to running
        points.toSortedMap().forEach { (day, delta) ->
            running += delta
            if (running < floor) return day to running
        }
        return points.keys.maxOrNull() to running
    }

    private fun money(cents: Long): String =
        String.format(Locale.US, "%.2f", cents / 100.0).replace('.', ',')

    /**
     * Verifica che [after] non peggiori il minimo storico dei conti e dei
     * salvadanai rispetto a [before]. Lancia [IllegalStateException] con un
     * messaggio leggibile se una delle operazioni renderebbe un saldo negativo.
     */
    fun assertNonNegativeAfter(
        accounts: List<LocalAccountEntity>,
        savings: List<LocalSavingsEntity>,
        before: List<LocalTransactionEntity>,
        after: List<LocalTransactionEntity>,
    ) {
        val beforeAccountPoints = dailyPoints(before, ::accountDeltas)
        val afterAccountPoints = dailyPoints(after, ::accountDeltas)
        accounts.forEach { account ->
            val beforeMin = runningMinimum(
                account.initialBalanceCents,
                beforeAccountPoints[account.uuid].orEmpty(),
            )
            val afterMin = runningMinimum(
                account.initialBalanceCents,
                afterAccountPoints[account.uuid].orEmpty(),
            )
            val floor = minOf(0L, beforeMin)
            if (afterMin < floor) {
                val (day, running) = firstBelow(
                    account.initialBalanceCents,
                    afterAccountPoints[account.uuid].orEmpty(),
                    floor,
                )
                val whenText = day?.let { " al ${it}" } ?: ""
                error(
                    "Saldo negativo per il conto ${account.name}$whenText: " +
                        "il saldo risultante sarebbe ${money(running)}.",
                )
            }
        }

        val beforeSavingsPoints = dailyPoints(before, ::savingsDeltas)
        val afterSavingsPoints = dailyPoints(after, ::savingsDeltas)
        savings.forEach { container ->
            val beforeMin = runningMinimum(0L, beforeSavingsPoints[container.uuid].orEmpty())
            val afterMin = runningMinimum(0L, afterSavingsPoints[container.uuid].orEmpty())
            val floor = minOf(0L, beforeMin)
            if (afterMin < floor) {
                val (day, running) = firstBelow(
                    0L,
                    afterSavingsPoints[container.uuid].orEmpty(),
                    floor,
                )
                val whenText = day?.let { " al ${it}" } ?: ""
                error(
                    "L'operazione renderebbe negativo il saldo del salvadanaio " +
                        "«${container.name}»$whenText (${money(running)}).",
                )
            }
        }
    }
}
