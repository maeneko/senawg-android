package org.maeneko.senawg.core.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingPlanTest {
    private val self = "org.maeneko.senawg"
    private fun lists(final: Final, proxy: String = "", direct: String = "", block: String = "") =
        RoutingSettings(mode = RoutingMode.LISTS, `final` = final, proxy = proxy, direct = direct, block = block)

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
}
