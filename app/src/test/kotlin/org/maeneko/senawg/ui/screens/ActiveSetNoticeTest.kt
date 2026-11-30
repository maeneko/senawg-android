package org.maeneko.senawg.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plate of the routing sheet while a named set is in force: its name, and where the rules are changed. */
class ActiveSetNoticeTest {
    @Test fun thePlateNamesTheSetAndTheScreenThatChangesIt() {
        assertEquals("Активен набор «Россия». Правила меняются в «Конфигурации».", activeSetNotice("Россия"))
        val text = activeSetNotice("Home")
        assertTrue(text, text.contains("Home"))
        assertTrue(text, text.contains("Конфигурации"))
        assertTrue(text, !text.contains("!"))
        assertTrue(text, !text.contains("успешно"))
    }
}
