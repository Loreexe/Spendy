package com.loreexe.spendy.ui.groups

import com.loreexe.spendy.data.model.GroupCashRequestDto
import com.loreexe.spendy.data.model.GroupExpenseDto
import com.loreexe.spendy.util.parseMoneyToCents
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

/** Spesa personale rimborsabile con il residuo ancora disponibile. */
data class RefundableGroupExpense(
    val expense: GroupExpenseDto,
    val remainingCents: Long,
)

/**
 * Importo già impegnato dai rimborsi della spesa, allineato al backend:
 * le richieste attive contano per l'intero importo, quelle rifiutate o
 * annullate solo per quanto eventualmente già pagato.
 */
fun reimbursementCommittedCents(
    expenseId: Int,
    cashRequests: List<GroupCashRequestDto>,
): Long = cashRequests
    .filter { it.kind == "reimbursement" && it.expenseId == expenseId }
    .sumOf { request ->
        if (request.status == "rejected" || request.status == "cancelled") {
            parseMoneyToCents(request.paidAmount)
        } else {
            parseMoneyToCents(request.amount)
        }
    }

/**
 * Spese personali del membro che hanno ancora un residuo rimborsabile.
 * Esclude quelle già interamente rimborsate o con richieste in corso.
 */
fun refundableGroupExpenses(
    expenses: List<GroupExpenseDto>,
    cashRequests: List<GroupCashRequestDto>,
    memberId: Int?,
): List<RefundableGroupExpense> = expenses.mapNotNull { expense ->
    if (expense.source != "personal" || expense.payerMemberId != memberId) {
        return@mapNotNull null
    }
    val remaining = parseMoneyToCents(expense.amount) -
        reimbursementCommittedCents(expense.id, cashRequests)
    if (remaining <= 0L) null else RefundableGroupExpense(expense, remaining)
}
