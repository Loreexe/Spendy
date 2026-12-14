package com.loreexe.spendy.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test

class MovementKindTest {
    @Test
    fun labelsForInvestmentAndBaseKindsAreReadable() {
        assertEquals("Acquisto investimento", movementKindLabel("investment_buy"))
        assertEquals("Vendita investimento", movementKindLabel("investment_sell"))
        assertEquals("Dividendo", movementKindLabel("investment_dividend"))
        assertEquals("Entrata", movementKindLabel("income"))
        assertEquals("Spesa", movementKindLabel("expense"))
        assertEquals("Trasferimento", movementKindLabel("transfer"))
    }

    @Test
    fun unknownKindFallsBackWithoutBlank() {
        assertEquals("custom_kind", movementKindLabel("custom_kind"))
        assertEquals("Movimento", movementKindLabel(""))
    }
}
