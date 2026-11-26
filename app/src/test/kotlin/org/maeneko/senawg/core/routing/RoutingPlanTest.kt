package org.maeneko.senawg.core.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingPlanTest {
    private val self = "org.maeneko.senawg"
    private fun lists(final: Final, proxy: String = "", direct: String = "", block: String = "") =
        RoutingSettings(mode = RoutingMode.LISTS, `final` = final)
            .withText(RouteAction.PROXY, proxy)
            .withText(RouteAction.DIRECT, direct)
            .withText(RouteAction.BLOCK, block)

    private fun plan(s: RoutingSettings) = planRouting(s, self)

    @Test fun noRulesIsAFullTunnel() {
        val p = plan(RoutingSettings())
        assertEquals(AppRouting.None, p.apps)
        assertNull(p.engine)
        assertTrue(p.warnings.isEmpty())
    }

    @Test fun sitesGoToTheEngine() {
        val p = plan(RoutingSettings(simple = SimpleRouting(SimpleKind.EXCEPT, "ozon.ru")))
        assertEquals(AppRouting.None, p.apps)
        assertEquals(RoutingConfig(Final.PROXY, listOf(RoutingRule(RouteAction.DIRECT, RuleKind.SUFFIX, "ozon.ru"))), p.engine)
    }

    @Test fun onlyTheseSitesNeedsTheEngineWithADirectDefault() {
        val p = plan(RoutingSettings(simple = SimpleRouting(SimpleKind.ONLY, "youtube.com")))
        assertEquals(Final.DIRECT, p.engine!!.`final`)
    }

    @Test fun directApplicationsStayOutOfTheVpn() {
        val p = plan(lists(Final.PROXY, direct = "processName:com.bank.app\nprocessName:$self\nprocessName:com.other"))
        assertEquals(AppRouting.Disallow(setOf("com.bank.app", "com.other")), p.apps)
        assertNull(p.engine) // nothing about sites: the interface routes everything
    }

    @Test fun applicationsAndSitesTogether() {
        val p = plan(lists(Final.PROXY, direct = "processName:com.bank.app\nsuffix:ozon.ru"))
        assertEquals(AppRouting.Disallow(setOf("com.bank.app")), p.apps)
        assertEquals(1, p.engine!!.rules.size)
        assertEquals(RuleKind.SUFFIX, p.engine!!.rules[0].kind)
    }

    @Test fun onlyTheseApplicationsAreAnAllowList() {
        val p = plan(lists(Final.DIRECT, proxy = "processName:org.telegram.messenger\nprocessName:com.x.y"))
        assertEquals(AppRouting.Allow(setOf("org.telegram.messenger", "com.x.y")), p.apps)
        assertNull(p.engine)
        assertTrue(p.warnings.isEmpty())
    }

    @Test fun anAllowListCannotAlsoRouteSites() {
        val p = plan(lists(Final.DIRECT, proxy = "processName:com.x.y\nsuffix:example.com"))
        assertEquals(AppRouting.Allow(setOf("com.x.y")), p.apps)
        assertNull(p.engine)
        assertEquals(1, p.warnings.size)
    }

    @Test fun theFirstRuleForAnApplicationWins() {
        val p = plan(lists(Final.PROXY, proxy = "processName:com.a", direct = "processName:com.a\nprocessName:com.b"))
        assertEquals(AppRouting.Disallow(setOf("com.b")), p.apps)
    }

    @Test fun blockedApplicationsAndPathsAreWarnedAbout() {
        val p = plan(lists(Final.PROXY, block = "processName:com.ads.app", direct = "processPath:/usr/bin/x\nruleset:geoip-ru"))
        assertEquals(AppRouting.None, p.apps)
        assertNull(p.engine)
        assertEquals(3, p.warnings.size)
    }

    @Test fun everythingDirectIsStillARouting() {
        // The only rule is about an application that goes direct anyway: nothing may go into the tunnel.
        val p = plan(lists(Final.DIRECT, direct = "processName:com.a"))
        assertEquals(RoutingConfig(Final.DIRECT, emptyList()), p.engine)
    }

    @Test fun engineOptionsFollowThePlan() {
        val cfg = RoutingConfig(Final.PROXY, listOf(RoutingRule(RouteAction.DIRECT, RuleKind.IP, "10.0.0.0/8")))
        val o = engineOptions(cfg, listOf("10.8.1.1"), listOf("192.168.1.1"), tunnelV6 = false, endpoint = "203.0.113.7", nativeExclude = false)
        assertEquals("proxy", o.`final`)
        assertEquals(EngineRule("direct", "ip", "10.0.0.0/8"), o.rules.single())
        assertEquals(VIRTUAL_DNS, o.dnsAddr)
        assertEquals(128, o.maxRoutes)
        assertEquals(1500, engineOptions(cfg, emptyList(), emptyList(), false, "", true).maxRoutes)
    }

    @Test fun simpleAppsStayOutOfTheVpnWithExcept() {
        val p = plan(RoutingSettings(simple = SimpleRouting(SimpleKind.EXCEPT, "", listOf("com.bank.app"))))
        assertEquals(AppRouting.Disallow(setOf("com.bank.app")), p.apps)
        assertNull(p.engine)
        assertEquals("Напрямую: 1 приложение", routingSummary(RoutingSettings(simple = SimpleRouting(SimpleKind.EXCEPT, "", listOf("com.bank.app"))), ANDROID_CAPABILITIES).text)
    }

    @Test fun simpleAppsAreTheOnlyOnesInTheVpnWithOnly() {
        val s = RoutingSettings(simple = SimpleRouting(SimpleKind.ONLY, "", listOf("a.b", "c.d")))
        assertEquals(AppRouting.Allow(setOf("a.b", "c.d")), plan(s).apps)
        assertEquals("Через VPN: 2 приложения", routingSummary(s, ANDROID_CAPABILITIES).text)
    }

    @Test fun simpleAppsAreIgnoredWithBlock() {
        val p = plan(RoutingSettings(simple = SimpleRouting(SimpleKind.BLOCK, "ads.example.com", listOf("a.b"))))
        assertEquals(AppRouting.None, p.apps)
    }

    @Test fun simpleAppsTravelToTheLists() {
        val s = RoutingSettings(simple = SimpleRouting(SimpleKind.EXCEPT, "ozon.ru", listOf("a.b")))
        assertEquals("suffix:ozon.ru\nprocessName:a.b", listsFromSimple(s)!!.textOf(RouteAction.DIRECT))
    }

    @Test fun simpleAppsAreKeptAndCheckedWhenLoaded() {
        fun load(apps: String) = sanitizeRouting(kotlinx.serialization.json.Json.parseToJsonElement(
            """{"final":"proxy","direct":"","proxy":"","block":"","simple":{"kind":"except","sites":"","apps":$apps}}"""))
        assertEquals(listOf("a.b", "c.d"), load("""["a.b","c.d","a.b"]""")!!.simple.apps)
        assertNull(load("""["not a package"]"""))
    }
}
