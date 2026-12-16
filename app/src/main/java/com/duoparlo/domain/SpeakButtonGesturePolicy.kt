package com.duoparlo.domain

enum class ReleaseGestureAction {
    LOCK_HANDS_FREE,
    STOP_LISTENING,
}

object SpeakButtonGesturePolicy {
    const val HOLD_THRESHOLD_MS: Long = 350L

    /**
     * Classifies pointer release on a dual-mode speak button:
     * - If the button was already locked in hands-free mode, releasing a tap stops listening.
     * - If the gesture was cancelled while not locked, stops listening cleanly.
     * - If held shorter than [HOLD_THRESHOLD_MS], locks hands-free mode (tap-to-keep-holding).
     * - If held for at least [HOLD_THRESHOLD_MS], stops listening on release (push-and-hold).
     */
    fun classifyRelease(
        wasHandsFreeLockedOnDown: Boolean,
        heldDurationMs: Long,
        wasCancelled: Boolean,
    ): ReleaseGestureAction {
        if (wasHandsFreeLockedOnDown) return ReleaseGestureAction.STOP_LISTENING
        if (wasCancelled) return ReleaseGestureAction.STOP_LISTENING
        return if (heldDurationMs < HOLD_THRESHOLD_MS) {
            ReleaseGestureAction.LOCK_HANDS_FREE
        } else {
            ReleaseGestureAction.STOP_LISTENING
        }
    }
}
