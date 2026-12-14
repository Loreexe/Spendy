package com.loreexe.spendy.ui.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountDeckPolicyTest {
    @Test
    fun gestureDisabledWithSingleAccountOrScrollablePage() {
        assertFalse(AccountDeckPolicy.deckGestureEnabled(accountCount = 1, needsScroll = false))
        assertFalse(AccountDeckPolicy.deckGestureEnabled(accountCount = 3, needsScroll = true))
        assertTrue(AccountDeckPolicy.deckGestureEnabled(accountCount = 2, needsScroll = false))
    }

    @Test
    fun shortScreensAndLargeFontsNeedScroll() {
        assertTrue(AccountDeckPolicy.needsPageScroll(maxHeightDp = 600f, fontScale = 1f))
        assertTrue(AccountDeckPolicy.needsPageScroll(maxHeightDp = 800f, fontScale = 1.4f))
        assertFalse(AccountDeckPolicy.needsPageScroll(maxHeightDp = 800f, fontScale = 1f))
    }
}
