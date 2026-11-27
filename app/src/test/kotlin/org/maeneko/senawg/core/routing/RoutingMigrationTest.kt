package org.maeneko.senawg.core.routing

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The old settings.json (flat text, 0.9.2) is migrated to the nested arrays as it is read, and written in the new shape. */
class RoutingMigrationTest {
    private val json = Json { encodeDefaults = true; explicitNulls = false }

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.readBytes().toString(Charsets.UTF_8)

    private fun fixture(): RoutingSettings {
        val routing = json.parseToJsonElement(resource("settings-0.9.2.json")).jsonObject["routing"]!!
        val clean = sanitizeRouting(routing)
        assertNotNull(clean)
        return clean!!
    }

    @Test fun readsTheOldFlatFileAsTheNestedModel() {
        val s = fixture()
        // The name of «Дом» in the file is the set's, not the routing's: Android shows its own label and the migration
        // must not lose a single rule over it.
        assertEquals(ROUTING_NAME, s.name)
        assertEquals(RoutingMode.LISTS, s.mode)
        assertEquals(Final.DIRECT, s.`final`)
        assertEquals(SimpleKind.EXCEPT, s.simple.kind)
        assertEquals(listOf("# мои сайты", "ozon.ru", "https://www.youtube.com/watch?v=1"), s.simple.sites)
        assertEquals(listOf("com.bank.app"), s.simple.apps)

        // 30+ sites, the comment and the blank lines handled, the programs lifted out without their prefix.
        assertEquals(27, s.through.sites.size)
        assertEquals("# через VPN", s.through.sites.first())
        assertTrue(s.through.sites.none { it.startsWith("processName:") })
        assertEquals(listOf("org.telegram.messenger", "com.example.app"), s.through.apps)
        assertEquals(14, s.bypass.sites.size)
        assertEquals("# напрямую", s.bypass.sites.first())
        assertEquals(listOf("com.bank.app"), s.bypass.apps)
        assertEquals(listOf("# реклама", "suffix:ads.example.com", "keyword:adservice", "ip:203.0.113.0/24"), s.block.sites)

        assertEquals(3, s.rules.size)
        assertEquals("Мои", s.rules[0].name)
        assertEquals(listOf("# личное", "suffix:example.com", "processName:org.telegram.messenger"), s.rules[0].lines)
        assertEquals("Правило 2", s.rules[1].name)
        assertEquals(false, s.rules[1].enabled)
        assertEquals(listOf("ip:203.0.113.0/24"), s.rules[1].lines)
        assertEquals("Напрямую", s.rules[2].name)
        assertEquals(listOf("suffix:local.example", "domain:exact.example"), s.rules[2].lines)
    }

    @Test fun writesOnlyTheNestedShape() {
        val s = fixture()
        val written = json.encodeToString(RoutingSettings.serializer(), s)
        val obj = json.parseToJsonElement(written).jsonObject

        for (key in listOf("through", "bypass", "block", "simple", "rules")) assertTrue("missing $key", obj.containsKey(key))
        assertTrue(obj.getValue("through") is JsonObject)
        assertTrue(obj.getValue("bypass") is JsonObject)
        assertTrue(obj.getValue("block") is JsonObject)
        // The flat copies are gone: 0.9.2 cannot read the arrays either, so they only doubled every file.
        for (key in listOf("proxy", "direct", "blockText")) assertFalse("unexpected $key", obj.containsKey(key))
    }

    @Test fun withTextSplitsAppsIntoTheGroup() {
        val s = fixture().withText(RouteAction.PROXY, "suffix:new.example\nprocessName:org.telegram.messenger")
        val obj = json.parseToJsonElement(json.encodeToString(RoutingSettings.serializer(), s)).jsonObject
        val through = obj.getValue("through").jsonObject
        assertEquals(listOf("suffix:new.example"), through.getValue("sites").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("suffix:new.example", s.through.sites.single())
        assertEquals(listOf("org.telegram.messenger"), s.through.apps)
    }

    @Test fun oldFileWithThreeLargeListsIsReadWhole() {
        // ~80 KB each: the old reader accepted each list on its own, and the migration must not add a smaller total.
        val big = (1..80).joinToString("\n") { "# " + "x".repeat(1000) }
        val input = buildJsonObject {
            put("final", "proxy")
            put("proxy", big)
            put("direct", big)
            put("block", big)
        }
        val s = sanitizeRouting(input)
        assertNotNull(s)
        val clean = s!!
        assertEquals(80, clean.through.sites.size)
        assertEquals(80, clean.bypass.sites.size)
        assertEquals(80, clean.block.sites.size)
        assertTrue(clean.simple.sites.isEmpty())
    }

    @Test fun androidRoutingKeySeesTheAppsOfSimple() {
        val a = RoutingSettings(simple = SimpleRouting(SimpleKind.EXCEPT, "a.com"))
        val b = a.copy(simple = a.simple.copy(apps = listOf("com.bank.app")))
        assertEquals(routingKey(a), routingKey(b))
        assertNotEquals(androidRoutingKey(a), androidRoutingKey(b))
    }

    @Test fun readWriteReadGivesTheSameModel() {
        val first = fixture()
        val written = json.encodeToString(RoutingSettings.serializer(), first)
        val second = sanitizeRouting(json.parseToJsonElement(written))
        assertEquals(first, second)
        // Idempotent: a second save changes nothing.
        assertEquals(written, json.encodeToString(RoutingSettings.serializer(), second!!))
    }

    @Test fun processNameLinesMoveToAppsAndKeepTheirOrder() {
        val s = sanitizeRouting(
            json.parseToJsonElement(
                """{"final":"proxy","proxy":"suffix:a.com\nprocessName:Spotify\nprocessName:spotify\n# my note\nprocessName:com.example.app","direct":"","block":""}""",
            ),
        )!!
        assertEquals(listOf("suffix:a.com", "# my note"), s.through.sites)
        assertEquals(listOf("Spotify", "spotify", "com.example.app"), s.through.apps)
    }

    @Test fun aProcessNameInTheBlockListStaysASiteWhenItParses() {
        val good = sanitizeRouting(
            json.parseToJsonElement(
                """{"final":"proxy","through":{"sites":[],"apps":[]},"bypass":{"sites":[],"apps":[]},"block":{"sites":["processName:spotify"]}}""",
            ),
        )!!
        assertEquals(BlockRouting(listOf("processName:spotify")), good.block)
        assertNull(
            sanitizeRouting(
                json.parseToJsonElement(
                    """{"final":"proxy","through":{"sites":[],"apps":[]},"bypass":{"sites":[],"apps":[]},"block":{"sites":["processName:a/b"]}}""",
                ),
            ),
        )
    }

    @Test fun theFilesRoutingNameIsIgnoredAndRuleNamesAreNot() {
        fun load(name: String) = sanitizeRouting(
            json.parseToJsonElement(
                """{"name":"$name","final":"proxy","through":{"sites":[]},"bypass":{"sites":[]},"block":{"sites":[]},""" +
                    """"rules":[{"name":"  Мои  ","action":"proxy","lines":"suffix:a.com"}]}""",
            ),
        )!!
        assertEquals(ROUTING_NAME, load("Дом").name)
        assertEquals(ROUTING_NAME, load("  Чужое  ").name)
        // A rule's own name is Android's to clean, as it always was: only the routing's name is the fixed label.
        assertEquals("Мои", load("Дом").rules.single().name)
    }

    @Test fun commentsAreKeptInListsAndRules() {
        val s = sanitizeRouting(
            json.parseToJsonElement(
                """{"final":"proxy","proxy":"# через VPN\nsuffix:a.com","direct":"# напрямую","block":"# блок\nsuffix:ads.example.com",""" +
                    """"rules":[{"name":"R","action":"direct","lines":"# шапка\nsuffix:b.com\n\nsuffix:c.com"}]}""",
            ),
        )!!
        assertEquals(listOf("# через VPN", "suffix:a.com"), s.through.sites)
        assertEquals(listOf("# напрямую"), s.bypass.sites)
        assertEquals(listOf("# блок", "suffix:ads.example.com"), s.block.sites)
        assertEquals(listOf("# шапка", "suffix:b.com", "suffix:c.com"), s.rules.single().lines)
    }

    @Test fun simpleSitesTakeTextAndArrays() {
        fun load(sites: String) = sanitizeRouting(
            json.parseToJsonElement(
                """{"final":"proxy","through":{"sites":[],"apps":[]},"bypass":{"sites":[],"apps":[]},"block":{"sites":[]},"simple":{"kind":"only","sites":$sites}}""",
            ),
        )!!.simple
        assertEquals(load("\"# note\\nexample.com\\n\\nexample.org\""), load("""["# note","example.com","example.org"]"""))
        assertEquals(listOf("# note", "example.com", "example.org"), load("\"# note\\nexample.com\\n\\nexample.org\"").sites)
    }

    @Test fun theWholeRoutingIsRefusedWhenOneLineIsWrong() {
        assertNull(
            sanitizeRouting(
                json.parseToJsonElement(
                    """{"final":"proxy","proxy":"suffix:a.com\nbad:x","direct":"","block":""}""",
                ),
            ),
        )
        assertNull(
            sanitizeRouting(
                json.parseToJsonElement(
                    """{"final":"proxy","through":{"sites":["suffix:a.com"],"apps":["a/b"]},"bypass":{"sites":[],"apps":[]},"block":{"sites":[]}}""",
                ),
            ),
        )
    }
}
