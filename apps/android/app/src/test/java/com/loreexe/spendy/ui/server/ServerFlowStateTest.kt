package com.loreexe.spendy.ui.server

import com.loreexe.spendy.data.HealthCheckResult
import com.loreexe.spendy.data.model.HealthDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ServerFlowStateTest {
    private fun health(origin: String, usedHttp: Boolean = false) = HealthCheckResult(
        origin = origin,
        health = HealthDto(status = "ok", service = "spendy", version = "1.0.0"),
        usedHttp = usedHttp,
    )

    @Test
    fun editingOriginClearsCheckedServerAndPendingHttp() {
        val state = ServerUiState(
            originInput = "https://old.example",
            health = health("https://old.example"),
            pendingHttp = health("http://old.example", usedHttp = true),
            error = "errore vecchio",
        )
        val edited = state.withOriginInput("https://new.example")

        assertNull(edited.health)
        assertNull(edited.pendingHttp)
        assertNull(edited.error)
        assertNull(edited.loginHealth())
        assertEquals("https://new.example", edited.originInput)
    }

    @Test
    fun editingOriginRequiresNewCheckBeforeLogin() {
        val checked = ServerUiState(
            originInput = "https://old.example",
            health = health("https://old.example"),
        )
        assertNotNull(checked.loginHealth())
        val beforeLoginOnOld = checked.loginHealth()?.origin
        val edited = checked.withOriginInput("https://other.example")
        assertNull(edited.loginHealth())
        assertEquals("https://old.example", beforeLoginOnOld)

        val rechecked = edited.copy(health = health("https://other.example"))
        assertEquals("https://other.example", rechecked.loginHealth()?.origin)
    }

    @Test
    fun sameOriginInputKeepsVerifiedServer() {
        val checked = ServerUiState(
            originInput = "https://old.example",
            health = health("https://old.example"),
        )
        val same = checked.withOriginInput("https://old.example")
        assertNotNull(same.health)
    }
}
