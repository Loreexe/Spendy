package com.loreexe.spendy.ui.accounts

import com.loreexe.spendy.data.model.AccountData
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountVisualsTest {
    private fun account(uuid: String, type: String, color: String = "") = AccountData(
        id = 0,
        uuid = uuid,
        name = uuid,
        type = type,
        balanceCents = 0,
        archived = false,
        color = color,
    )

    @Test
    fun allCashAccountsUseCognacWallet() {
        val visuals = accountVisuals(
            listOf(
                account("contanti-1", "cash"),
                account("contanti-2", "cash"),
            ),
        )

        assertEquals(2, visuals.size)
        visuals.forEach { visual ->
            assertEquals(AccountVisual.Wallet(forest = false), visual)
        }
    }

    @Test
    fun selectedColorIsSharedWithTheWeb() {
        val visuals = accountVisuals(
            listOf(
                account("carta-blu", "card", "blue"),
                account("contanti-foresta", "cash", "forest"),
            ),
        )

        assertEquals(AccountVisual.Card(CardMaterial.BLUE), visuals[0])
        assertEquals(AccountVisual.Wallet(forest = true), visuals[1])
    }

    @Test
    fun cardMaterialsFollowTheWebOrder() {
        val accounts = listOf(
            account("conto", "checking"),
            account("altro", "other"),
            account("carta", "card"),
        )

        val visuals = accountVisuals(accounts)

        assertEquals(AccountVisual.Card(CardMaterial.GREEN), visuals[0])
        assertEquals(AccountVisual.Card(CardMaterial.BLUE), visuals[1])
        assertEquals(AccountVisual.Card(CardMaterial.PLUM), visuals[2])
        // La stessa lista produce sempre lo stesso materiale per la carta.
        assertEquals(visuals, accountVisuals(accounts))
    }
}
