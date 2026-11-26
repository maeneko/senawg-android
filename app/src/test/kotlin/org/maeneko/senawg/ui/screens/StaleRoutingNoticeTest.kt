package org.maeneko.senawg.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The stale-routing notice: the app's own reconnect is told, and the button appears only when it has given up. */
class StaleRoutingNoticeTest {
    @Test fun whileTheAppReconnectsTheNoticeSaysSoAndOffersNothing() {
        assertEquals(
            StaleRoutingNotice("Правила маршрутизации изменились — переподключаюсь, чтобы они заработали.", null),
            staleRoutingNotice(auto = true),
        )
        assertNull(staleRoutingNotice(auto = true).actionLabel)
    }

    @Test fun onceTheTriesAreSpentThePersonGetsTheButton() {
        assertEquals(
            StaleRoutingNotice("Правила маршрутизации изменились и пока не действуют.", "Переподключиться"),
            staleRoutingNotice(auto = false),
        )
    }
}
