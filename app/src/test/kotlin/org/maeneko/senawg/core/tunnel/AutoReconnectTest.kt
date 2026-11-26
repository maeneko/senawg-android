package org.maeneko.senawg.core.tunnel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The automatic reconnect after a routing change: a minute between tries, three in a row, a fresh row after two quiet minutes. */
class AutoReconnectTest {
    private val minute = 60_000L
    private val quiet = 120_000L

    @Test fun theFirstAttemptIsAllowedAtOnce() {
        val policy = AutoReconnect()
        assertTrue(policy.mayAuto(0))
        assertTrue(policy.hasBudget(0))
        assertEquals(0L, policy.waitMs(0))
    }

    @Test fun attemptsAreNoCloserThanAMinute() {
        val policy = AutoReconnect()
        policy.noteAttempt(0)
        assertFalse(policy.mayAuto(1))
        assertFalse(policy.mayAuto(minute - 1))
        assertEquals(minute - 30_000, policy.waitMs(30_000))
        assertTrue(policy.mayAuto(minute))
        assertEquals(0L, policy.waitMs(minute))
    }

    @Test fun threeAttemptsInARowAndThenTheAllowanceIsSpent() {
        val policy = AutoReconnect()
        policy.noteAttempt(0)
        policy.noteAttempt(minute)
        policy.noteAttempt(2 * minute)
        // A minute has passed since the third, but the row is spent.
        assertFalse(policy.mayAuto(3 * minute))
        assertFalse(policy.hasBudget(3 * minute))
        assertNull(policy.waitMs(3 * minute))
    }

    @Test fun twoQuietMinutesStartTheAllowanceOver() {
        val policy = AutoReconnect()
        policy.noteAttempt(0)
        policy.noteAttempt(minute)
        policy.noteAttempt(2 * minute)
        // 119 s after the last attempt the row is still spent; at 120 s it starts over.
        assertFalse(policy.hasBudget(2 * minute + quiet - 1))
        assertTrue(policy.hasBudget(2 * minute + quiet))
        assertTrue(policy.mayAuto(2 * minute + quiet))
        assertEquals(0L, policy.waitMs(2 * minute + quiet))
    }

    @Test fun aSingleAttemptIsForgottenAfterTheQuietTime() {
        val policy = AutoReconnect()
        policy.noteAttempt(0)
        assertFalse(policy.mayAuto(minute - 1))
        // The minute had passed long ago, and the quiet time since the attempt starts a fresh row.
        assertTrue(policy.mayAuto(quiet))
        policy.noteAttempt(quiet)
        // The new row counts from this attempt, not from the one before the quiet time.
        assertFalse(policy.mayAuto(quiet + minute - 1))
        assertTrue(policy.mayAuto(quiet + minute))
    }

    @Test fun aManualReconnectResetsTheRow() {
        val policy = AutoReconnect()
        policy.noteAttempt(0)
        policy.noteAttempt(minute)
        policy.noteAttempt(2 * minute)
        assertFalse(policy.mayAuto(3 * minute))
        policy.reset()
        assertTrue(policy.hasBudget(3 * minute))
        assertTrue(policy.mayAuto(3 * minute))
    }

    /** A busy answer is followed by one immediate try, which still counts: a row of quick tries cannot go on for ever. */
    @Test fun anImmediateRetryCountsTowardTheLimit() {
        val policy = AutoReconnect()
        policy.noteAttempt(0)
        policy.noteAttempt(2_500)
        policy.noteAttempt(5_000)
        assertFalse(policy.hasBudget(5_001))
    }
}
