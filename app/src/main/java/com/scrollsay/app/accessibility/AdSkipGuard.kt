package com.scrollsay.app.accessibility

import java.util.ArrayDeque

/**
 * Decides when ScrollSay may move past an ad. It stops loops on the same ad,
 * enforces a gap between swipes, and caps actions per minute.
 */
class AdSkipGuard(
    private val minGapMs: Long = 1_500L,
    private val sameSignatureCooldownMs: Long = 3_000L,
    private val maxSameSignatureActions: Int = 2,
    private val maxActionsPerMinute: Int = 7,
) {
    private val actionTimes = ArrayDeque<Long>()
    private var lastSignature: String? = null
    private var lastActionAt = 0L
    private var sameSignatureCount = 0
    private var hasActed = false

    fun tryAcquire(signature: String, now: Long): Boolean {
        while (actionTimes.isNotEmpty() && now - actionTimes.peekFirst() > 60_000L) {
            actionTimes.pollFirst()
        }
        if (actionTimes.size >= maxActionsPerMinute) return false
        if (hasActed && now - lastActionAt < minGapMs) return false

        if (signature == lastSignature) {
            if (sameSignatureCount >= maxSameSignatureActions) return false
            if (hasActed && now - lastActionAt < sameSignatureCooldownMs) return false
            sameSignatureCount++
        } else {
            sameSignatureCount = 1
        }

        lastSignature = signature
        lastActionAt = now
        hasActed = true
        actionTimes.addLast(now)
        return true
    }

    fun reset() {
        lastSignature = null
        sameSignatureCount = 0
        hasActed = false
    }
}
