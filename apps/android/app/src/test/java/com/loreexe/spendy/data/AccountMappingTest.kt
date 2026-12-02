package com.loreexe.spendy.data

import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.data.model.AccountDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountMappingTest {
    @Test
    fun serverAccountKeepsLastUsedAndParsesBalance() {
        val account = mapAccountDto(
            AccountDto(
                id = 7,
                uuid = "conto-1",
                name = "Conto corrente",
                type = "checking",
                color = "blue",
                balance = "3640.18",
                archived = false,
                lastUsedAt = "2026-12-01T18:06:00+01:00",
            ),
        )

        assertEquals(AccountData(
            id = 7,
            uuid = "conto-1",
            name = "Conto corrente",
            type = "checking",
            balanceCents = 364_018L,
            archived = false,
            color = "blue",
            lastUsedAt = "2026-12-01T18:06:00+01:00",
        ), account)
    }

    @Test
    fun neverUsedAccountHasNullLastUsed() {
        val account = mapAccountDto(
            AccountDto(
                id = 8,
                uuid = "conto-2",
                name = "Mai usato",
                type = "cash",
                balance = "0.00",
            ),
        )

        assertNull(account.lastUsedAt)
    }
}
