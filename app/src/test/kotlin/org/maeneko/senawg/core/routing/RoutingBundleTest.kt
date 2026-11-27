package org.maeneko.senawg.core.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The file «Экспорт» writes and «Импорт» reads: a desktop bundle or a bare routing object, checked all or nothing. */
class RoutingBundleTest {
    /** Every part of the model that the file must carry: notes, «Простой», programs, the three nested groups. */
    private fun sample() = RoutingSettings(
        mode = RoutingMode.LISTS,
        simple = SimpleRouting(
            SimpleKind.EXCEPT,
            listOf("# мои сайты", "ozon.ru"),
            listOf("com.bank.app"),
        ),
        through = RoutingList(
            sites = listOf("# через VPN", "suffix:example.com", "ip:203.0.113.0/24"),
            apps = listOf("org.telegram.messenger"),
        ),
        bypass = RoutingList(
            sites = listOf("# напрямую", "domain:exact.example"),
            apps = listOf("com.example.app"),
        ),
        block = BlockRouting(listOf("# реклама", "keyword:adservice")),
        final = Final.DIRECT,
        rules = listOf(
            AdvancedRule(
                "Мои",
                RouteAction.PROXY,
                listOf("# личное", "suffix:example.com", "processName:org.telegram.messenger"),
            ),
            AdvancedRule("Блок", RouteAction.BLOCK, listOf("ip:198.51.100.0/24"), enabled = false),
        ),
    )

    private fun ok(read: BundleRead): RoutingSettings {
        assertTrue("ожидалось чтение, а не «${(read as? BundleRead.Err)?.message}»", read is BundleRead.Ok)
        return (read as BundleRead.Ok).routing
    }

    private fun err(read: BundleRead): BundleRead.Err {
        assertTrue("ожидалась ошибка, а прочитано ${read as? BundleRead.Ok}", read is BundleRead.Err)
        return read as BundleRead.Err
    }

    @Test fun exportWritesTheDesktopBundleInOrder() {
        val text = exportBundle(sample(), exportedAt = 1_700_000_000_000)
        assertTrue(
            text,
            text.startsWith(
                "{\n" +
                    "  \"format\": \"senawg-routing\",\n" +
                    "  \"version\": 1,\n" +
                    "  \"exportedAt\": 1700000000000,\n" +
                    "  \"routing\": {",
            ),
        )
        // The nested shape the serializer writes, not the flat texts of 0.9.2.
        assertTrue(text.contains("\"through\": {"))
        assertTrue(text.contains("\"bypass\": {"))
        assertTrue(text.contains("\"block\": {"))
        // The name goes out in the desktop's shape, as the fixed label the interface shows.
        assertTrue(text.contains("\"name\": \"$ROUTING_NAME\""))
    }

    @Test fun exportedBundleReadsBackIdentically() {
        val text = exportBundle(sample(), exportedAt = 1_700_000_000_000)
        val routing = ok(readBundle(text))
        assertEquals(sample(), routing)
        // The notes and the programs survive as they were typed.
        assertEquals("# мои сайты", routing.simple.sites.first())
        assertEquals(listOf("com.bank.app"), routing.simple.apps)
        assertEquals(listOf("# реклама", "keyword:adservice"), routing.block.sites)
        assertEquals("processName:org.telegram.messenger", routing.rules[0].lines.last())
        assertEquals(listOf("# через VPN", "suffix:example.com", "ip:203.0.113.0/24"), routing.through.sites)
    }

    @Test fun readsAPlainRoutingObject() {
        val text = """
            {
              "name": "Плоский",
              "mode": "lists",
              "final": "proxy",
              "through": {"sites": ["# заметка", "suffix:example.com"], "apps": ["org.telegram.messenger"]},
              "bypass": {"sites": ["domain:exact.example"], "apps": []},
              "block": {"sites": []}
            }
        """.trimIndent()
        val routing = ok(readBundle(text))
        // The file's own name is not the routing's name here: it is the interface's fixed label.
        assertEquals(ROUTING_NAME, routing.name)
        assertEquals(RoutingMode.LISTS, routing.mode)
        assertEquals(Final.PROXY, routing.`final`)
        assertEquals(listOf("# заметка", "suffix:example.com"), routing.through.sites)
        assertEquals(listOf("org.telegram.messenger"), routing.through.apps)
        assertEquals(listOf("domain:exact.example"), routing.bypass.sites)
    }

    @Test fun aBundleWithoutVersionIsTheFirstOne() {
        val text = """
            {
              "format": "senawg-routing",
              "routing": {"mode": "lists", "final": "direct", "through": {"sites": []}, "bypass": {"sites": []}, "block": {"sites": []}}
            }
        """.trimIndent()
        assertEquals(ROUTING_NAME, ok(readBundle(text)).name)
    }

    @Test fun anotherFormatIsRefused() {
        val text = """
            {"format": "other", "version": 1, "routing": {"final": "proxy"}}
        """.trimIndent()
        val error = err(readBundle(text))
        assertTrue(error.message, error.message.contains("SenAWG"))
        assertNull(error.line)
        assertNull(error.column)
    }

    @Test fun aNewerVersionIsRefused() {
        val text = """
            {"format": "senawg-routing", "version": 2, "routing": {"final": "proxy"}}
        """.trimIndent()
        val error = err(readBundle(text))
        assertTrue(error.message, error.message.contains("более новой версии"))
        assertNull(error.line)
    }

    @Test fun brokenJsonCarriesThePosition() {
        val text = """
            {
              "format": "senawg-routing",
              "version": 1,
              "routing": {,}
            }
        """.trimIndent()
        val error = err(readBundle(text))
        assertTrue(error.message, error.message.isNotBlank())
        // The stray comma is the first character of the fourth line's object, at column 15.
        assertEquals(error.message, 4, error.line)
        assertEquals(error.message, 15, error.column)
    }

    @Test fun emptyTextIsRefused() {
        val error = err(readBundle(""))
        assertTrue(error.message, error.message.isNotBlank())
    }

    @Test fun aFileOverOneMegabyteIsRefused() {
        val text = "{\"pad\":\"" + "x".repeat(ROUTING_BUNDLE_MAX_BYTES) + "\"}"
        val error = err(readBundle(text))
        assertTrue(error.message, error.message.contains("1 МБ"))
        assertNull(error.line)
    }

    @Test fun invalidRuleLinesAreRefused() {
        // «not a domain» is not a suffix the sanitizer takes; the whole file goes rather than half of it.
        val text = """
            {
              "mode": "lists",
              "final": "proxy",
              "through": {"sites": ["suffix:not a domain"]},
              "bypass": {"sites": []},
              "block": {"sites": []}
            }
        """.trimIndent()
        val error = err(readBundle(text))
        assertTrue(error.message, error.message.isNotBlank())
        assertNull(error.line)
        assertNull(error.column)
    }

    @Test fun aBundleWithoutRoutingIsRefused() {
        val text = """{"format": "senawg-routing", "version": 1}"""
        val error = err(readBundle(text))
        assertTrue(error.message, error.message.contains("правил"))
    }
}
