package com.loreexe.spendy.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ServerRepositoryLogoutTest {
    @Test
    fun logoutRevokesRemoteBeforeClearingLocalSession() = runBlocking {
        val steps = mutableListOf<String>()
        performLogout(
            revokeRemote = { steps.add("remote") },
            clearLocal = { steps.add("local") },
        )
        assertEquals(listOf("remote", "local"), steps)
    }

    @Test
    fun logoutStillClearsLocalSessionWhenNetworkFails() = runBlocking {
        val steps = mutableListOf<String>()
        performLogout(
            revokeRemote = {
                steps.add("remote-failed")
                throw IOException("offline")
            },
            clearLocal = { steps.add("local") },
        )
        assertEquals(listOf("remote-failed", "local"), steps)
    }

    @Test
    fun logoutClearsLocalSessionWhenThereIsNoRemoteOrigin() = runBlocking {
        var cleared = false
        performLogout(
            revokeRemote = { /* nessuna chiamata */ },
            clearLocal = { cleared = true },
        )
        assertTrue(cleared)
    }
}
