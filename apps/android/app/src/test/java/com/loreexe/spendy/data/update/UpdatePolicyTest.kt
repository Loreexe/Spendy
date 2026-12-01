package com.loreexe.spendy.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    @Test
    fun promptsForANewerVersion() {
        assertTrue(
            UpdatePolicy.shouldPrompt(
                currentVersion = "0.9.3",
                latestVersion = "0.9.4",
                ignoredVersion = null,
                hasProfile = true,
            ),
        )
    }

    @Test
    fun doesNotPromptForTheSameOrOlderVersion() {
        assertFalse(
            UpdatePolicy.shouldPrompt("0.9.3", "0.9.3", null, hasProfile = true),
        )
        assertFalse(
            UpdatePolicy.shouldPrompt("0.9.3", "0.9.2", null, hasProfile = true),
        )
    }

    @Test
    fun doesNotPromptAnIgnoredVersion() {
        assertFalse(
            UpdatePolicy.shouldPrompt("0.9.3", "0.9.4", "0.9.4", hasProfile = true),
        )
    }

    @Test
    fun doesNotPromptWithoutAProfile() {
        assertFalse(
            UpdatePolicy.shouldPrompt("0.9.3", "0.9.4", null, hasProfile = false),
        )
    }
}
