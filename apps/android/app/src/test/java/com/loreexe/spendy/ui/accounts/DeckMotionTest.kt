package com.loreexe.spendy.ui.accounts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckMotionTest {
    @Test
    fun activeCardStartsAndEndsUnderTheDeck() {
        val start = DeckMotion.poseAt(0f)
        assertEquals(0f, start.x, 0.001f)
        assertEquals(0f, start.y, 0.001f)
        assertEquals(1f, start.scale, 0.001f)

        val end = DeckMotion.poseAt(1f)
        assertEquals(0f, end.x, 0.001f)
        assertEquals(78f, end.y, 0.001f)
        assertEquals(0.895f, end.scale, 0.001f)
    }

    @Test
    fun cardLiftsThenMovesAsideBeforeGoingUnder() {
        val lift = DeckMotion.poseAt(0.22f)
        val side = DeckMotion.poseAt(0.45f)
        val under = DeckMotion.poseAt(0.8f)

        assertTrue("la carta deve salire", lift.y < 0f)
        assertTrue("la carta deve spostarsi di lato", side.x > lift.x)
        assertTrue("la carta deve scendere sotto", under.y > side.y)
        assertTrue("la carta deve restare nel profilo del mazzo", side.x <= 78f)
    }

    @Test
    fun underCardsRiseAsTheTopCardLeaves() {
        val before = DeckMotion.underPose(1f - DeckMotion.easedProgress(0f))
        val after = DeckMotion.underPose(1f - DeckMotion.easedProgress(0.7f))

        assertTrue(after.y < before.y)
        assertTrue(after.scale > before.scale)
        assertEquals(0f, DeckMotion.underPose(0f).y, 0.001f)
    }

    @Test
    fun detailFollowsTheCardThatTakesTheScene() {
        assertEquals(0, DeckMotion.activeIndex(0, 0.2f, 4))
        assertEquals(1, DeckMotion.activeIndex(0, 0.8f, 4))
        assertEquals(2, DeckMotion.activeIndex(1, 0.8f, 4))
        assertEquals(3, DeckMotion.activeIndex(2, 0.8f, 4))
    }

    @Test
    fun deckWrapsFromLastCardToFirst() {
        assertEquals(0, DeckMotion.activeIndex(3, 0.8f, 4))
        assertEquals(3, DeckMotion.activeIndex(3, 0.2f, 4))
        assertEquals(0, DeckMotion.activeIndex(0, 0.1f, 4))
        assertEquals(0, DeckMotion.activeIndex(0, 0.9f, 1))
    }

    @Test
    fun cardIndexesCycleBothWays() {
        assertEquals(0, DeckMotion.nextIndex(3, 4))
        assertEquals(1, DeckMotion.nextIndex(0, 4))
        assertEquals(3, DeckMotion.previousIndex(0, 4))
        assertEquals(2, DeckMotion.previousIndex(3, 4))
        assertEquals(0, DeckMotion.nextIndex(0, 1))
        assertEquals(0, DeckMotion.previousIndex(0, 1))
    }

    @Test
    fun draggingDownMovesThePreviousCardBackUp() {
        assertEquals(0.9f, DeckMotion.dragProgress(100f, 1000f, forward = false), 0.001f)
        assertEquals(0.6f, DeckMotion.dragProgress(200f, 500f, forward = false), 0.001f)
        assertEquals(0.1f, DeckMotion.dragProgress(-100f, 1000f, forward = true), 0.001f)
    }

    @Test
    fun ranksWrapAroundTheStack() {
        assertEquals(0, deckRank(2, 2, 4))
        assertEquals(0, deckRank(0, 0, 4))
        assertEquals(3, deckRank(1, 2, 4))
    }
}
