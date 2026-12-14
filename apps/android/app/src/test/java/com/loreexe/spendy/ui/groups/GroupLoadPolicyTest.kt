package com.loreexe.spendy.ui.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupLoadPolicyTest {
    @Test
    fun failureKeepsPreviousDataAndRecordsSectionError() {
        val errors = mutableMapOf<String, String>()
        val result = GroupLoadPolicy.merge(
            previous = listOf("vecchia spesa"),
            result = Result.failure(IllegalStateException("Rete giù")),
            errors = errors,
            section = "Spese",
            fallbackMessage = "Spese non aggiornate.",
        )
        assertEquals(listOf("vecchia spesa"), result)
        assertEquals("Rete giù", errors["Spese"])
        assertEquals("Aggiornamento parziale: Spese non aggiornati.", GroupLoadPolicy.summary(errors))
    }

    @Test
    fun successUpdatesDataAndClearsPreviousError() {
        val errors = mutableMapOf("Spese" to "vecchio errore")
        val result = GroupLoadPolicy.merge(
            previous = listOf("vecchia spesa"),
            result = Result.success(listOf("nuova spesa")),
            errors = errors,
            section = "Spese",
            fallbackMessage = "Spese non aggiornate.",
        )
        assertEquals(listOf("nuova spesa"), result)
        assertNull(GroupLoadPolicy.summary(errors))
    }
}
