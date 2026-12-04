package com.loreexe.spendy.ui.groups

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupMathTest {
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
