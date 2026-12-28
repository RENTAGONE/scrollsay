package com.scrollsay.app.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdSkipGuardTest {
    @Test
    fun firstAdIsAllowedAndImmediateRepeatIsBlocked() {
        val guard = AdSkipGuard(minGapMs = 1_000, sameSignatureCooldownMs = 3_000, maxSameSignatureActions = 2)
        assertTrue(guard.tryAcquire("sponsored|cool shoes", 10_000))
        assertFalse(guard.tryAcquire("sponsored|cool shoes", 10_400))
    }

    @Test
    fun sameAdRetriesAfterTheMinimumGapButNotBeforeTheCooldown() {
        val guard = AdSkipGuard(minGapMs = 1_000, sameSignatureCooldownMs = 3_000, maxSameSignatureActions = 2)
        assertTrue(guard.tryAcquire("sponsored|cool shoes", 10_000))
        assertFalse(guard.tryAcquire("sponsored|cool shoes", 11_500))
        assertTrue(guard.tryAcquire("sponsored|cool shoes", 13_500))
    }

    @Test
    fun sameAdIsNeverTriedMoreThanTheLimit() {
        val guard = AdSkipGuard(minGapMs = 1_000, sameSignatureCooldownMs = 3_000, maxSameSignatureActions = 2)
        assertTrue(guard.tryAcquire("sponsored|cool shoes", 10_000))
        assertTrue(guard.tryAcquire("sponsored|cool shoes", 13_500))
        assertFalse(guard.tryAcquire("sponsored|cool shoes", 20_000))
        assertFalse(guard.tryAcquire("sponsored|cool shoes", 30_000))
    }

    @Test
    fun aNewAdIsAllowedAfterTheMinimumGap() {
        val guard = AdSkipGuard(minGapMs = 1_000, sameSignatureCooldownMs = 3_000, maxSameSignatureActions = 2)
        assertTrue(guard.tryAcquire("sponsored|cool shoes", 10_000))
        assertTrue(guard.tryAcquire("sponsored|new phone", 11_200))
    }

    @Test
    fun actionsAreCappedPerMinute() {
        val guard = AdSkipGuard(
            minGapMs = 1_000,
            sameSignatureCooldownMs = 3_000,
            maxSameSignatureActions = 2,
            maxActionsPerMinute = 3,
        )
        assertTrue(guard.tryAcquire("a", 10_000))
        assertTrue(guard.tryAcquire("b", 11_100))
        assertTrue(guard.tryAcquire("c", 12_200))
        assertFalse(guard.tryAcquire("d", 13_300))

        // Once the oldest action is more than a minute old, the window has room again.
        assertTrue(guard.tryAcquire("d", 71_000))
    }

    @Test
    fun resetAllowsTheSameSignatureAgain() {
        val guard = AdSkipGuard(minGapMs = 1_000, sameSignatureCooldownMs = 3_000, maxSameSignatureActions = 2)
        assertTrue(guard.tryAcquire("same", 10_000))
        assertTrue(guard.tryAcquire("same", 13_500))
        assertFalse(guard.tryAcquire("same", 17_000))

        guard.reset()
        assertTrue(guard.tryAcquire("same", 18_100))
    }
}
