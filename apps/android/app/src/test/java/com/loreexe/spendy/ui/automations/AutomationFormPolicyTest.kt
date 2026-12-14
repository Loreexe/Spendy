package com.loreexe.spendy.ui.automations

import com.loreexe.spendy.data.model.AutomationData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AutomationFormPolicyTest {
    private fun input(
        kind: String = "transfer",
        source: String = "cont1",
        savingsUuid: String = "sav1",
        amount: String = "25,00",
        intervalCount: String = "2",
        intervalUnit: String = "month",
        nextRunOn: String = "2026-12-20",
        advance: String = "3",
        anchorDay: Int? = 15,
    ) = AutomationFormPolicy.Input(
        kind = kind,
        sourceAccountUuid = source,
        activeAccountUuids = setOf("cont1"),
        savingsUuid = savingsUuid,
        savingsUuids = setOf("sav1"),
        amount = amount,
        intervalCount = intervalCount,
        intervalUnit = intervalUnit,
        nextRunOn = nextRunOn,
        advanceDays = advance,
        description = "Accantonamento",
        editingAnchorDay = anchorDay,
        status = "active",
    )

    @Test
    fun validAutomationBuildsAndPreservesAnchorDay() {
        assertNull(AutomationFormPolicy.validate(input()))
        val built = AutomationFormPolicy.build(input(anchorDay = 27))
        assertNotNull(built)
        assertEquals(27, built?.anchorDay)
        assertEquals(2500L, built?.amountCents)
        assertEquals(2, built?.intervalCount)
        assertEquals(3, built?.advanceNoticeDays)
    }

    @Test
    fun transferRequiresSavingsAndActiveAccount() {
        assertNotNull(AutomationFormPolicy.validate(input(savingsUuid = "")))
        assertNotNull(AutomationFormPolicy.validate(input(savingsUuid = "missing")))
        assertNotNull(AutomationFormPolicy.validate(input(source = "archived")))
        assertNull(AutomationFormPolicy.validate(input(kind = "expense", savingsUuid = "")))
    }

    @Test
    fun invalidAmountIntervalAdvanceAndDateAreRejected() {
        assertNotNull(AutomationFormPolicy.validate(input(amount = "")))
        assertNotNull(AutomationFormPolicy.validate(input(amount = "abc")))
        assertNotNull(AutomationFormPolicy.validate(input(amount = "0")))
        assertNotNull(AutomationFormPolicy.validate(input(intervalCount = "0")))
        assertNotNull(AutomationFormPolicy.validate(input(intervalCount = "1.5")))
        assertNotNull(AutomationFormPolicy.validate(input(advance = "-1")))
        assertNotNull(AutomationFormPolicy.validate(input(advance = "x")))
        assertNotNull(AutomationFormPolicy.validate(input(nextRunOn = "20/12/2026")))
        assertNotNull(AutomationFormPolicy.validate(input(intervalUnit = "hour")))
    }

    @Test
    fun newAutomationUsesDefaultAnchorDay() {
        val editing: AutomationData? = null
        assertEquals(1, AutomationFormPolicy.anchorDay(editing))
        val built = AutomationFormPolicy.build(input(anchorDay = null))
        assertEquals(1, built?.anchorDay)
    }
}
