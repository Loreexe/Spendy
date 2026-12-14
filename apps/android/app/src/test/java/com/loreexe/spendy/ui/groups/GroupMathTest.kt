package com.loreexe.spendy.ui.groups

import com.loreexe.spendy.data.model.GroupCashRequestDto
import com.loreexe.spendy.data.model.GroupExpenseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupMathTest {
    private fun expense(
        id: Int,
        amount: String,
        memberId: Int? = 7,
        source: String = "personal",
    ) = GroupExpenseDto(
        id = id,
        source = source,
        amount = amount,
        payerMemberId = memberId,
    )

    private fun request(
        id: Int,
        expenseId: Int?,
        amount: String,
        status: String = "pending",
        paidAmount: String = "0.00",
    ) = GroupCashRequestDto(
        id = id,
        kind = "reimbursement",
        status = status,
        expenseId = expenseId,
        amount = amount,
        paidAmount = paidAmount,
    )

    @Test
    fun refundableExpensesExcludesFullyReimbursedAndClampsRemaining() {
        val expenses = listOf(
            expense(1, "100.00"),
            expense(2, "50.00"),
            expense(3, "80.00", source = "group"),
            expense(4, "20.00", memberId = 9),
        )
        val requests = listOf(
            request(10, expenseId = 1, amount = "40.00"),
            request(11, expenseId = 1, amount = "60.00", status = "pending"),
            // Rifiutata ma con 10 euro già pagati: conta solo il pagato.
            request(12, expenseId = 2, amount = "30.00", status = "rejected", paidAmount = "10.00"),
        )

        val refundable = refundableGroupExpenses(expenses, requests, memberId = 7)

        assertEquals(listOf(2), refundable.map { it.expense.id })
        assertEquals(4_000, refundable.single().remainingCents)
        assertEquals(10_000, reimbursementCommittedCents(1, requests))
    }

    @Test
    fun refundableWithoutRequestsKeepsWholeAmount() {
        val refundable = refundableGroupExpenses(
            listOf(expense(1, "12.34")),
            emptyList(),
            memberId = 7,
        )
        assertEquals(1_234, refundable.single().remainingCents)
        assertTrue(refundableGroupExpenses(emptyList(), emptyList(), 7).isEmpty())
    }

    @Test
    fun equalSplitIncludesPayerAndKeepsRemainder() {
        val split = equalGroupSplit(10_000, 2)
        assertEquals(3_333, split.shareCents)
        assertEquals(3_334, split.payerCents)
        assertEquals(10_000, split.shareCents * 2 + split.payerCents)
    }

    @Test
    fun equalSplitWithoutParticipantsIsAllOnPayer() {
        val split = equalGroupSplit(4_500, 0)
        assertEquals(0, split.shareCents)
        assertEquals(4_500, split.payerCents)
    }

    @Test
    fun equalSplitAvoidsZeroShares() {
        val split = equalGroupSplit(2, 3)
        assertEquals(0, split.shareCents)
        assertEquals(2, split.payerCents)
    }

    @Test
    fun moneyUsesApiDecimalFormat() {
        assertEquals("12.34", groupMoney(1_234))
        assertEquals("0.05", groupMoney(5))
    }
}
