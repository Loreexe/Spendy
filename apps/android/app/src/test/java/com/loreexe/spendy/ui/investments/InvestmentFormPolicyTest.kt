package com.loreexe.spendy.ui.investments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InvestmentFormPolicyTest {
    private fun operation(
        kind: String = "buy",
        quantity: String = "",
        unitPrice: String = "",
        total: String = "",
        commission: String = "0.00",
        amount: String = "",
        date: String = "2026-12-14",
    ) = InvestmentFormPolicy.OperationInput(
        kind = kind,
        date = date,
        quantity = quantity,
        unitPrice = unitPrice,
        total = total,
        commission = commission,
        amount = amount,
        description = "",
    )

    @Test
    fun editingPrefillsTotalFromGrossAmount() {
        assertEquals("12.34", InvestmentFormPolicy.prefillTotal(1234))
        assertEquals("", InvestmentFormPolicy.prefillTotal(null))
        assertEquals("", InvestmentFormPolicy.prefillTotal(0))
    }

    @Test
    fun operationRequiresTwoValidValuesAndRejectsInvalidNumbers() {
        assertNotNull(InvestmentFormPolicy.validateOperation(operation(quantity = "2")))
        assertNull(InvestmentFormPolicy.validateOperation(operation(quantity = "2", unitPrice = "10")))
        assertNull(InvestmentFormPolicy.validateOperation(operation(quantity = "2", total = "20")))
        assertNull(InvestmentFormPolicy.validateOperation(operation(unitPrice = "10", total = "20")))
        assertNotNull(InvestmentFormPolicy.validateOperation(operation(quantity = "abc", unitPrice = "10")))
        assertNotNull(InvestmentFormPolicy.validateOperation(operation(quantity = "0", unitPrice = "10")))
        assertNotNull(InvestmentFormPolicy.validateOperation(operation(quantity = "2", unitPrice = "10", date = "14/12/2026")))
    }

    @Test
    fun dividendRequiresPositiveAmount() {
        assertNull(InvestmentFormPolicy.validateOperation(operation(kind = "dividend", amount = "15,50")))
        assertNotNull(InvestmentFormPolicy.validateOperation(operation(kind = "dividend", amount = "")))
        assertNotNull(InvestmentFormPolicy.validateOperation(operation(kind = "dividend", amount = "abc")))
    }

    @Test
    fun buildOperationNormalizesInvalidInputsToNull() {
        val built = InvestmentFormPolicy.buildOperation(
            operation(quantity = "1,50", unitPrice = "10", total = "15.00", commission = "1,00"),
        )
        assertNotNull(built)
        assertEquals("1.5", built?.quantity)
        assertEquals("10", built?.unitPrice)
        assertEquals(1500L, built?.totalCents)
        assertEquals(100L, built?.commissionCents)
        assertNull(
            InvestmentFormPolicy.buildOperation(operation(quantity = "abc", unitPrice = "10")),
        )
    }

    @Test
    fun positionRejectsInvalidOpeningAndCurrentPrice() {
        fun position(
            name: String = "ETF",
            currentPrice: String = "",
            quantity: String = "",
            unitPrice: String = "",
            total: String = "",
        ) = InvestmentFormPolicy.PositionInput(
            name = name,
            identifier = "",
            currentPrice = currentPrice,
            quantity = quantity,
            unitPrice = unitPrice,
            total = total,
            openingDate = "2026-12-14",
        )

        assertNull(InvestmentFormPolicy.validatePosition(position()))
        assertNull(InvestmentFormPolicy.validatePosition(position(quantity = "2", unitPrice = "10")))
        assertNotNull(InvestmentFormPolicy.validatePosition(position(name = "")))
        assertNotNull(InvestmentFormPolicy.validatePosition(position(currentPrice = "x")))
        assertNotNull(InvestmentFormPolicy.validatePosition(position(quantity = "2")))
        assertNotNull(InvestmentFormPolicy.validatePosition(position(quantity = "2", total = "0")))
        assertNotNull(InvestmentFormPolicy.buildPosition(position(quantity = "2", unitPrice = "10", total = "20")))
    }
}
