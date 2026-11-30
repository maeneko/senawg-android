package org.maeneko.senawg.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The line under the set's card: the sheet does not change the set, and says where it is changed and how to get the editor back. */
class ActiveSetHintTest {
    @Test fun theHintNamesTheScreenAndTheWayBackToTheEditor() {
        val hint = activeSetHint()
        assertEquals("Набор меняется только в «Конфигурации». Для ручной правки нажмите там «По умолчанию».", hint)
        assertTrue(hint, hint.contains("Конфигурации"))
        assertTrue(hint, hint.contains("По умолчанию"))
        assertFalse(hint, hint.contains("!"))
        assertFalse(hint, hint.contains("успешно"))
    }
}
