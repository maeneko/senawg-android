package org.maeneko.senawg.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.maeneko.senawg.core.config.TunnelStats
import org.maeneko.senawg.core.settings.ByteUnits
import org.maeneko.senawg.core.settings.TrafficView
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.tunnel.TunnelState
import org.maeneko.senawg.core.tunnel.TunnelStatus

/** The pills above the server bar: the stopwatch first, then the traffic in the form Настройки ask for — and nothing at all before a connection exists. */
class UsagePillsTest {
    private val since = 1_000_000L
    private val now = since + 3_600_000L + 47 * 60_000L + 14_000 // 1:47:14 into the run
    private val stats = TunnelStats(rxBytes = 3_100_000_000L, txBytes = 1_800_000_000L)

    private fun state(
        status: TunnelStatus = TunnelStatus.UP,
        since: Long? = this.since,
        stats: TunnelStats? = this.stats,
    ) = TunnelState("t", status, stats = stats, since = since)

    private fun pills(traffic: TrafficView, units: ByteUnits = ByteUnits.DECIMAL, state: TunnelState = state()) =
        usagePills(state, UiSettings(traffic = traffic, units = units), now)

    @Test
    fun nothingBeforeTheTunnelIsUp() {
        assertNull("ничего на экране подключения", usagePills(state(status = TunnelStatus.CONNECTING), UiSettings(), now))
        assertNull("ничего в покое", usagePills(state(status = TunnelStatus.DOWN), UiSettings(), now))
        assertNull("ничего при ошибке", usagePills(state(status = TunnelStatus.ERROR), UiSettings(), now))
    }

    @Test
    fun aMissingStopwatchStillShowsTheTraffic() {
        // As on the desktop: no `since` costs the clock, not the counters.
        assertEquals(
            listOf(UsagePill(null, "4,9 ГБ", "Скачано и отправлено с момента подключения: 4,9 ГБ")),
            pills(TrafficView.TOTAL, state = state(since = null)),
        )
        assertEquals(
            listOf(
                UsagePill(null, "↓ 3,1 ГБ", "Скачано: 3,1 ГБ"),
                UsagePill(null, "↑ 1,8 ГБ", "Отправлено: 1,8 ГБ"),
            ),
            pills(TrafficView.SPLIT, state = state(since = null)),
        )
        assertNull("нет since при спрятанном трафике — сказать нечего", pills(TrafficView.HIDDEN, state = state(since = null)))
    }

    @Test
    fun noCountersNoLine() {
        // The desktop asks for the counters as well as the connection: a stopwatch alone does not fill the line.
        assertNull("нет счётчиков — нет и строки", pills(TrafficView.TOTAL, state = state(stats = null)))
        assertNull("нет счётчиков при спрятанном трафике", pills(TrafficView.HIDDEN, state = state(stats = null)))
    }

    @Test
    fun theStopwatchReadsHoursMinutesSeconds() {
        assertEquals(
            listOf(UsagePill(SenIcon.Clock, "1:47:14", "Время подключения: 1 час 47 минут")),
            pills(TrafficView.HIDDEN),
        )
    }

    @Test
    fun totalTrafficIsOnePillForBothDirections() {
        assertEquals(
            listOf(
                UsagePill(SenIcon.Clock, "1:47:14", "Время подключения: 1 час 47 минут"),
                UsagePill(null, "4,9 ГБ", "Скачано и отправлено с момента подключения: 4,9 ГБ"),
            ),
            pills(TrafficView.TOTAL),
        )
    }

    @Test
    fun splitTrafficIsTwoPillsThatSayWhichWay() {
        assertEquals(
            listOf(
                UsagePill(SenIcon.Clock, "1:47:14", "Время подключения: 1 час 47 минут"),
                UsagePill(null, "↓ 3,1 ГБ", "Скачано: 3,1 ГБ"),
                UsagePill(null, "↑ 1,8 ГБ", "Отправлено: 1,8 ГБ"),
            ),
            pills(TrafficView.SPLIT),
        )
    }

    @Test
    fun theUnitsOfTheSettingsAreTheOnesShown() {
        val binary = pills(TrafficView.SPLIT, ByteUnits.BINARY)
        assertEquals("↓ 2,9 ГиБ", binary?.get(1)?.text)
        assertEquals("Отправлено: 1,7 ГиБ", binary?.get(2)?.description)
    }

    @Test
    fun hiddenTrafficLeavesTheStopwatchAlone() {
        assertEquals(listOf(UsagePill(SenIcon.Clock, "1:47:14", "Время подключения: 1 час 47 минут")), pills(TrafficView.HIDDEN))
    }
}
