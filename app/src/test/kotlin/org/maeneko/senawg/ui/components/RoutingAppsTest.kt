package org.maeneko.senawg.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** The routing tabs show a list's sites in the field and its applications apart; what is saved must come back as it was typed. */
class RoutingAppsTest {
    @Test fun sitesAndApplicationsAreToldApart() {
        assertEquals("a.com\nb.org" to listOf("org.telegram.messenger"), splitApps("a.com\nprocessName:org.telegram.messenger\nb.org"))
    }

    @Test fun applicationsGoAfterTheSites() {
        assertEquals("a.com\nprocessName:x.y", joinApps("a.com", listOf("x.y")))
        assertEquals("processName:x.y", joinApps("", listOf("x.y")))
        assertEquals("a.com", joinApps("a.com", emptyList()))
    }

    @Test fun aLineJustBegunIsKept() {
        // «a.com» and Enter: the field must get its new empty line back, or the cursor could never reach it.
        val saved = joinApps("a.com\n", listOf("x.y"))
        assertEquals("a.com\n" to listOf("x.y"), splitApps(saved))
        assertEquals("a.com\n" to emptyList<String>(), splitApps(joinApps("a.com\n", emptyList())))
    }

    @Test fun typingKeepsTheApplications() {
        var list = joinApps("", listOf("x.y"))
        for (typed in listOf("v", "vk", "vk.", "vk.com", "vk.com\n", "vk.com\nya.ru")) list = joinApps(typed, splitApps(list).second)
        assertEquals("vk.com\nya.ru" to listOf("x.y"), splitApps(list))
    }

    @Test fun anApplicationIsListedOnce() {
        assertEquals(listOf("x.y"), splitApps("processName:x.y\nPROCESSNAME: x.y").second)
    }

    @Test fun aRuleGetsExactlyTheChosenApplications() {
        val text = "suffix:a.com\nprocessName:x.y\n# note\nprocessName:old.app"
        assertEquals("suffix:a.com\nprocessName:x.y\n# note\nprocessName:new.app", withApps(text, listOf("x.y", "new.app")))
        assertEquals("processName:x.y", withApps("", listOf("x.y")))
        assertEquals("suffix:a.com", withApps("suffix:a.com\nprocessName:x.y\n", emptyList()))
    }
}
