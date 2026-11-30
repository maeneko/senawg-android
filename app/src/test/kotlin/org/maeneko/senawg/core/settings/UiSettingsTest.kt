package org.maeneko.senawg.core.settings

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiSettingsTest {
    @Test
    fun ipAddresses() {
        listOf("1.1.1.1", "255.255.255.255", "2001:db8::1", "::1", "fe80::1").forEach { assertTrue(it, isIpAddress(it)) }
        listOf("", "256.1.1.1", "1.1.1", "01.1.1.1", "example.com", "1.1.1.1:53", "1.1.1.1/24", "[::1]", "gggg::1").forEach { assertFalse(it, isIpAddress(it)) }
    }

    @Test
    fun customDnsWinsOverTheKeysDns() {
        val key = listOf("10.8.1.1")
        assertEquals(key, resolveDns(key, UiSettings()))
        assertEquals(listOf("9.9.9.9"), resolveDns(key, UiSettings(dnsCustom = listOf("9.9.9.9"))))
    }

    @Test
    fun sanitizeKeepsWhatIsValid() {
        assertEquals(listOf("9.9.9.9", "1.1.1.1"), UiSettings(dnsCustom = listOf("9.9.9.9", "1.1.1.1", "9.9.9.9", "8.8.8.8")).sanitized().dnsCustom)
        assertEquals(emptyList<String>(), UiSettings(dnsCustom = listOf("9.9.9.9", "not-an-ip")).sanitized().dnsCustom)
        assertEquals(30, UiSettings(recheckSec = 5).sanitized().recheckSec)
        assertEquals(0, UiSettings(recheckSec = 0).sanitized().recheckSec)
        assertEquals(3600, UiSettings(recheckSec = 3600).sanitized().recheckSec)
        assertEquals(30, UiSettings(recheckSec = 3601).sanitized().recheckSec)
    }

    @Test
    fun readsTheDesktopsSpellingOfSettings() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val s = json.decodeFromString<UiSettings>("""{"traffic":"split","units":"binary","theme":"dark","dnsCustom":["9.9.9.9"],"autoUpdate":true,"pywal":false}""")
        assertEquals(TrafficView.SPLIT, s.traffic)
        assertEquals(ByteUnits.BINARY, s.units)
        assertEquals(ThemeMode.DARK, s.theme)
        assertTrue(Json.encodeToString(UiSettings()).contains("\"traffic\":\"total\"").not()) // defaults are not written
    }

    @Test
    fun routingIsKeptOnlyWhileEveryLineParses() {
        val good = org.maeneko.senawg.core.routing.RoutingSettings(simple = org.maeneko.senawg.core.routing.SimpleRouting(sites = "example.com"))
        assertEquals(good, UiSettings(routing = good).sanitized().routing)
        val bad = good.withText(org.maeneko.senawg.core.routing.RouteAction.PROXY, "nonsense:line")
        assertEquals(org.maeneko.senawg.core.routing.ROUTING_DEFAULTS, UiSettings(routing = bad).sanitized().routing)
        assertEquals(org.maeneko.senawg.core.routing.ROUTING_DEFAULTS, UiSettings().sanitized().routing)
    }

    @Test
    fun oldFileWithoutNotificationFieldsReadsTheDefaults() {
        val old = Json.decodeFromString<UiSettings>("""{"theme":"dark","autoUpdate":false}""")
        assertEquals(ThemeMode.DARK, old.theme)
        assertEquals(emptyList<String>(), old.notifiedIds)
        assertTrue(old.accountNotifications)
    }

    @Test
    fun dohUrlIsAWholeHttpsUrl() {
        assertTrue(isDohUrl("https://1.1.1.1/dns-query"))
        assertTrue(isDohUrl("https://dns.example.com/q"))
        assertFalse(isDohUrl("http://dns.example.com/q"))
        assertFalse(isDohUrl("https://"))
        assertFalse(isDohUrl(""))
        assertEquals("", UiSettings(dohUrl = "ftp://x").sanitized().dohUrl)
        assertEquals("https://dns.example.com/q", UiSettings(dohUrl = "https://dns.example.com/q").sanitized().dohUrl)
    }
}
