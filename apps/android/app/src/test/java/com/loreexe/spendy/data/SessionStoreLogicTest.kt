package com.loreexe.spendy.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionStoreLogicTest {
    private fun profile(
        id: String,
        origin: String = "https://spendy.example.com",
        displayName: String = "Mario Rossi",
        remoteUserId: Int? = null,
    ) = ServerProfile(
        id = id,
        origin = origin,
        displayName = displayName,
        remoteUserId = remoteUserId,
    )

    @Test
    fun matchesExactOriginAndUserIdIgnoringDisplayName() {
        val profiles = listOf(
            profile("a", displayName = "Mario Rossi", remoteUserId = 7),
            profile("b", displayName = "Altro", remoteUserId = 8),
        )
        val index = findServerProfileIndex(
            profiles,
            "https://spendy.example.com",
            remoteUserId = 7,
            displayName = "Nome cambiato",
        )
        assertEquals(0, index)
    }

    @Test
    fun sameDisplayNameWithDifferentUserIdIsDifferentProfile() {
        val profiles = listOf(
            profile("a", displayName = "Mario Rossi", remoteUserId = 7),
        )
        val index = findServerProfileIndex(
            profiles,
            "https://spendy.example.com",
            remoteUserId = 8,
            displayName = "Mario Rossi",
        )
        assertEquals(-1, index)
    }

    @Test
    fun legacyProfileWithoutUserIdIsMatchedByOriginAndDisplayName() {
        val profiles = listOf(
            profile("legacy", displayName = "Mario Rossi", remoteUserId = null),
        )
        val index = findServerProfileIndex(
            profiles,
            "https://spendy.example.com",
            remoteUserId = 7,
            displayName = "Mario Rossi",
        )
        assertEquals(0, index)
    }

    @Test
    fun exactUserIdWinsOverLegacyFallback() {
        val profiles = listOf(
            profile("legacy", displayName = "Mario Rossi", remoteUserId = null),
            profile("exact", displayName = "Mario Rossi", remoteUserId = 7),
        )
        val index = findServerProfileIndex(
            profiles,
            "https://spendy.example.com",
            remoteUserId = 7,
            displayName = "Mario Rossi",
        )
        assertEquals(1, index)
    }

    @Test
    fun doesNotMatchAcrossOrigins() {
        val profiles = listOf(
            profile("a", origin = "https://server-a.example", remoteUserId = 7),
        )
        val index = findServerProfileIndex(
            profiles,
            "https://server-b.example",
            remoteUserId = 7,
            displayName = "Mario Rossi",
        )
        assertEquals(-1, index)
    }
}
