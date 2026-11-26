package org.maeneko.senawg.core.tunnel

/** An automatic reconnect is not made sooner than this after the previous one: a rule changed by hand is one wish, not a burst of them. */
const val AUTO_RECONNECT_EVERY_MS = 60_000L

/** How many automatic reconnects may follow one another before the app leaves the rest to the person. */
const val AUTO_RECONNECT_TRIES = 3

/** Without an attempt for this long the series is over: the next change starts with a full allowance again. */
const val AUTO_RECONNECT_QUIET_MS = 120_000L

/**
 * Whether the app may bring the tunnel up again by itself after the routing changed under it, as the desktop's auto-reconnect
 * does: at most one attempt a minute, at most [tries] in a row, and the allowance starts over after [quietMs] of quiet, after a
 * reconnect made by hand, or once the new rules are in force. Time is passed in, so the policy is plain Kotlin and testable.
 */
class AutoReconnect(
    private val everyMs: Long = AUTO_RECONNECT_EVERY_MS,
    private val tries: Int = AUTO_RECONNECT_TRIES,
    private val quietMs: Long = AUTO_RECONNECT_QUIET_MS,
) {
    private var attempts = 0

    /** When the last counted attempt was made; null until there is one. */
    private var lastAt: Long? = null

    /** An attempt may start at [nowMs]: a minute has passed since the last one, and the row is not spent. */
    fun mayAuto(nowMs: Long): Boolean {
        forgetOld(nowMs)
        if (attempts >= tries) return false
        val last = lastAt ?: return true
        return nowMs - last >= everyMs
    }

    /** How long to wait at [nowMs] for the next attempt: 0 when it may start now, null when the allowance is spent. */
    fun waitMs(nowMs: Long): Long? {
        forgetOld(nowMs)
        if (attempts >= tries) return null
        val last = lastAt ?: return 0L
        return (everyMs - (nowMs - last)).coerceAtLeast(0L)
    }

    /** Whether the row has attempts left; what the notice shows while the app is working on its own. */
    fun hasBudget(nowMs: Long): Boolean {
        forgetOld(nowMs)
        return attempts < tries
    }

    /** Counts an attempt made at [nowMs]. */
    fun noteAttempt(nowMs: Long) {
        forgetOld(nowMs)
        attempts += 1
        lastAt = nowMs
    }

    /** The rules are in force again, or the person reconnected by hand: the row starts over. */
    fun reset() {
        attempts = 0
        lastAt = null
    }

    private fun forgetOld(nowMs: Long) {
        val last = lastAt ?: return
        if (nowMs - last >= quietMs) reset()
    }
}
