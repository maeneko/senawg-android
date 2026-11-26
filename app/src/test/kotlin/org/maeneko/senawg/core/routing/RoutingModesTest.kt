package org.maeneko.senawg.core.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The lists and «Продвинутые» each keep their own settings; switching says which is in force and changes no answer. */
class RoutingModesTest {
    private fun answers(s: RoutingSettings) = resolveRouting(s, ANDROID_CAPABILITIES)

    @Test fun simpleBecomesTheLists() {
        val s = RoutingSettings(simple = SimpleRouting(SimpleKind.ONLY, "youtube.com", listOf("org.telegram.messenger")))
        val l = asLists(s)
        assertEquals(RoutingMode.LISTS, l.mode)
        assertEquals("suffix:youtube.com\nprocessName:org.telegram.messenger", l.textOf(RouteAction.PROXY))
        assertEquals(Final.DIRECT, l.`final`)
        assertEquals(answers(s), answers(l))
    }

    @Test fun listsBecomeTheFirstRules() {
        val s = RoutingSettings(
            mode = RoutingMode.LISTS, `final` = Final.DIRECT,
            through = RoutingList(listOf("suffix:a.com")), block = BlockRouting(listOf("suffix:ads.com")),
        )
        val a = asAdvanced(s)
        assertEquals(RoutingMode.RULES, a.mode)
        assertEquals(listOf("Через VPN", "Напрямую", "Блокировать"), a.rules.map { it.name })
        assertEquals(answers(s), answers(a))
        assertEquals(s.textOf(RouteAction.PROXY), a.textOf(RouteAction.PROXY)) // the lists are kept
    }

    @Test fun rulesAlreadySetAreKept() {
        val rules = listOf(AdvancedRule("Мои", RouteAction.DIRECT, "suffix:b.com"))
        val s = RoutingSettings(mode = RoutingMode.LISTS, through = RoutingList(listOf("suffix:a.com")), rules = rules)
        assertEquals(rules, asAdvanced(s).rules)
        val r = s.copy(mode = RoutingMode.RULES)
        assertSame(r, asAdvanced(r))
    }

    @Test fun switchingBackKeepsBoth() {
        val s = RoutingSettings(mode = RoutingMode.LISTS, bypass = RoutingList(listOf("suffix:a.com")))
        val on = asAdvanced(s).let { it.copy(rules = it.rules + AdvancedRule("Ещё", RouteAction.BLOCK, "suffix:ads.com")) }
        val off = asLists(on)
        assertEquals(answers(s), answers(off))
        assertEquals(on.rules, asAdvanced(off).rules)
    }

    @Test fun theChipSaysWhatGoesWhere() {
        fun chip(s: RoutingSettings) = routingChip(s, ANDROID_CAPABILITIES).text
        val apps = (1..8).map { "com.app$it" }
        assertEquals(
            "Через VPN: 2 сайта, 8 приложений",
            chip(RoutingSettings(mode = RoutingMode.LISTS, `final` = Final.DIRECT, through = RoutingList(listOf("a.com", "b.com"), apps))),
        )
        assertEquals("В обход VPN: 1 сайт", chip(RoutingSettings(mode = RoutingMode.LISTS, bypass = RoutingList(listOf("a.com")))))
        assertEquals(
            "Через VPN: 1 · В обход VPN: 2",
            chip(RoutingSettings(mode = RoutingMode.LISTS, through = RoutingList(listOf("a.com")), bypass = RoutingList(listOf("b.com"), listOf("x.y")))),
        )
        assertEquals("Всё через VPN", chip(RoutingSettings(mode = RoutingMode.LISTS, through = RoutingList(listOf("a.com")))))
        assertEquals("В обход VPN: 2 сайта", chip(RoutingSettings(simple = SimpleRouting(SimpleKind.EXCEPT, "a.com b.com"))))
        val rules = RoutingSettings(mode = RoutingMode.RULES, rules = listOf(AdvancedRule("Мои", RouteAction.DIRECT, "a.com")))
        assertEquals(routingSummary(rules, ANDROID_CAPABILITIES), routingChip(rules, ANDROID_CAPABILITIES))
    }
}
