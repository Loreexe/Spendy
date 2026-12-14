package com.loreexe.spendy.ui.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLockPolicyTest {
    @Test
    fun locksAtSixtySecondsInBackground() {
        assertFalse(LocalLockPolicy.shouldLock(0))
        assertFalse(LocalLockPolicy.shouldLock(59_999))
        assertTrue(LocalLockPolicy.shouldLock(60_000))
        assertTrue(LocalLockPolicy.shouldLock(120_000))
    }

    @Test
    fun respectsCustomTimeout() {
        assertFalse(LocalLockPolicy.shouldLock(1_999, timeoutMs = 2_000))
        assertTrue(LocalLockPolicy.shouldLock(2_000, timeoutMs = 2_000))
    }
}
