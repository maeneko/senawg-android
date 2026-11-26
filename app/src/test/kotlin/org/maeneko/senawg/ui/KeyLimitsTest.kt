package org.maeneko.senawg.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maeneko.senawg.core.ma7.Tone
import org.maeneko.senawg.core.sen.BlockReason
import org.maeneko.senawg.core.sen.SenLimits
import org.maeneko.senawg.core.sen.SubscriptionStatus
import org.maeneko.senawg.core.settings.ByteUnits

/** The key card's words without the screen: the capsule, the days left, the traffic line and its bar. */
class KeyLimitsTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private val inDays = { d: Long -> now + d * day }

    // ------------------------------------------------------------- the state capsule

    @Test fun aKeyTheServerDidNotStopIsActive() {
        assertEquals(KeyState.ACTIVE, keyState(SenLimits(expiresAtMs = inDays(30)), SubscriptionStatus.OK, now))
        assertEquals(KeyState.ACTIVE, keyState(null, SubscriptionStatus.OK, now))
        assertEquals("Активен", keyStateText(KeyState.ACTIVE))
        assertEquals(Tone.SUCCESS, keyStateTone(KeyState.ACTIVE))
    }

    @Test fun theEndOfThePlanIsSeenBeforeTheServerSaysIt() {
        assertEquals(KeyState.EXPIRED, keyState(SenLimits(expiresAtMs = now - 1), SubscriptionStatus.OK, now))
        assertEquals(KeyState.EXPIRED, keyState(SenLimits(expiresAtMs = inDays(30), blocked = BlockReason.EXPIRED), SubscriptionStatus.OK, now))
        assertEquals("Срок истёк", keyStateText(KeyState.EXPIRED))
        // The last second still counts as a working key.
        assertEquals(KeyState.ACTIVE, keyState(SenLimits(expiresAtMs = now + 1), SubscriptionStatus.OK, now))
    }

    @Test fun eachStopHasItsOwnWords() {
        assertEquals(KeyState.TRAFFIC, keyState(SenLimits(blocked = BlockReason.TRAFFIC), SubscriptionStatus.OK, now))
        assertEquals("Закончился трафик", keyStateText(KeyState.TRAFFIC))
        assertEquals(KeyState.BLOCKED, keyState(SenLimits(blocked = BlockReason.MANUAL), SubscriptionStatus.OK, now))
        assertEquals(KeyState.BLOCKED, keyState(SenLimits(blocked = BlockReason.API), SubscriptionStatus.OK, now))
        assertEquals("Заблокирован", keyStateText(KeyState.BLOCKED))
        assertEquals(Tone.ERROR, keyStateTone(KeyState.TRAFFIC))
        assertEquals(Tone.ERROR, keyStateTone(KeyState.BLOCKED))
    }

    @Test fun theServerHasTheLastWord() {
        assertEquals(KeyState.REVOKED, keyState(SenLimits(expiresAtMs = inDays(30)), SubscriptionStatus.REVOKED, now))
        assertEquals("Отозван", keyStateText(KeyState.REVOKED))
        // No plan known and the last check failed: «нет связи», not «активен».
        assertEquals(KeyState.OFFLINE, keyState(null, SubscriptionStatus.OFFLINE, now))
        assertEquals("Нет связи", keyStateText(KeyState.OFFLINE))
        assertEquals(Tone.INFO, keyStateTone(KeyState.OFFLINE))
        // But an ended plan is true whatever the last exchange did.
        assertEquals(KeyState.EXPIRED, keyState(SenLimits(expiresAtMs = inDays(-1)), SubscriptionStatus.OFFLINE, now))
    }

    @Test fun theDateBehindTheCapsuleGivesTheReasonAndTheDay() {
        val detail = keyStateDetail(SenLimits(expiresAtMs = now - day, blocked = BlockReason.EXPIRED), SubscriptionStatus.OK, now)
        assertTrue(detail, detail.startsWith("Срок ключа истёк, действовал до"))
        assertTrue(keyStateDetail(SenLimits(blocked = BlockReason.MANUAL), SubscriptionStatus.OK, now).startsWith("Ключ заблокирован в панели"))
        assertTrue(keyStateDetail(SenLimits(blocked = BlockReason.API), SubscriptionStatus.OK, now).startsWith("Ключ заблокирован через API"))
        assertTrue(keyStateDetail(SenLimits(blocked = BlockReason.TRAFFIC), SubscriptionStatus.OK, now).startsWith("Трафик по ключу закончился"))
        // No end date: nothing to add after the reason.
        assertEquals("Ключ работает", keyStateDetail(SenLimits(limitBytes = 1000), SubscriptionStatus.OK, now))
    }

    // --------------------------------------------------------------- the days left

    @Test fun theDaysAreRoundedUpToTheLastOne() {
        assertEquals(7, keyDaysLeft(inDays(6) + 1, now))
        assertEquals(1, keyDaysLeft(now + 1, now))
        assertEquals(0, keyDaysLeft(now, now))
        assertEquals(0, keyDaysLeft(now - day, now))
        assertNull(keyDaysLeft(null, now))
    }

    @Test fun aDayIsSpokenInTheRightNumber() {
        assertEquals("остался 1 день", keyDaysText(inDays(1), now))
        assertEquals("осталось 3 дня", keyDaysText(inDays(3), now))
        assertEquals("осталось 11 дней", keyDaysText(inDays(11), now))
        assertEquals("остался 21 день", keyDaysText(inDays(21), now))
        assertEquals("осталось 300 дней", keyDaysText(inDays(300), now))
        assertEquals("без срока", keyDaysText(null, now))
        // The state capsule has already said it; a second capsule would only repeat it.
        assertNull(keyDaysText(inDays(-1), now))
    }

    @Test fun theLastWeekTakesTheAccent() {
        assertTrue(keyDaysSoon(inDays(6), now))
        assertTrue(keyDaysSoon(now + 1, now))
        assertFalse(keyDaysSoon(inDays(7), now))
        assertFalse(keyDaysSoon(inDays(30), now))
        assertFalse(keyDaysSoon(null, now))
        assertFalse(keyDaysSoon(inDays(-1), now))
    }

    @Test fun theDaysCapsuleKeepsTheDateForAReader() {
        assertTrue(keyDaysDetail(inDays(12), now).startsWith("осталось 12 дней, до "))
        assertEquals("Ключ без срока", keyDaysDetail(null, now))
    }

    // ------------------------------------------------------------------- traffic

    @Test fun theTrafficIsWhatIsSpentOfTheLimit() {
        val limits = SenLimits(limitBytes = 1_000_000_000_000, usedBytes = 1_800_000_000)
        assertEquals("1,8\u00A0ГБ из 1\u00A0ТБ", keyTrafficText(limits, ByteUnits.DECIMAL))
        assertEquals("1,7\u00A0ГиБ из 931,3\u00A0ГиБ", keyTrafficText(limits, ByteUnits.BINARY))    }

    @Test fun noFigureOrNoLimitInWords() {
        assertEquals("без лимита", keyTrafficText(SenLimits(expiresAtMs = inDays(30)), ByteUnits.DECIMAL))
        assertEquals("без лимита", keyTrafficText(SenLimits(limitBytes = 0, usedBytes = 10), ByteUnits.DECIMAL))
        assertEquals("израсходовано неизвестно", keyTrafficText(SenLimits(limitBytes = 1_000_000_000_000), ByteUnits.DECIMAL))
        // A key the server limits nothing for has no traffic line at all.
        assertNull(keyTrafficText(null, ByteUnits.DECIMAL))
    }

    @Test fun theBarFillsUpAndTurnsRedAtTheEnd() {
        assertEquals(0.5f, keyTrafficFraction(SenLimits(limitBytes = 1000, usedBytes = 500))!!, 0.0001f)
        assertEquals(1f, keyTrafficFraction(SenLimits(limitBytes = 1000, usedBytes = 5000))!!, 0.0001f)
        assertNull(keyTrafficFraction(SenLimits(limitBytes = 1000)))
        assertNull(keyTrafficFraction(SenLimits(limitBytes = 0, usedBytes = 1)))
        assertNull(keyTrafficFraction(null))

        assertTrue(keyTrafficFull(SenLimits(limitBytes = 1000, usedBytes = 1000)))
        assertTrue(keyTrafficFull(SenLimits(limitBytes = 1_000_000, usedBytes = 10, blocked = BlockReason.TRAFFIC)))
        assertFalse(keyTrafficFull(SenLimits(limitBytes = 1000, usedBytes = 999)))
        assertFalse(keyTrafficFull(null))
    }
}
