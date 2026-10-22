package org.maeneko.senawg.core.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private fun key(n: Int) = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { n.toByte() })

class ImportTest {
    private val conf = "[Interface]\nAddress = 10.8.1.2/32\nDNS = 1.1.1.1\nPrivateKey = ${key(1)}\nJc = 4\nS1 = 20\nS2 = 30\nH1 = 11\nH2 = 22\nH3 = 33\nH4 = 44\n\n[Peer]\nPublicKey = ${key(2)}\nAllowedIPs = 0.0.0.0/0\nEndpoint = 203.0.113.7:51820\n"

    @Test
    fun aPastedConfIsImportedUnderTheGivenOrADefaultName() {
        assertEquals("AmneziaWG", parseImport(conf).tunnel.name)
        assertEquals("my-phone", parseImport(conf, "  my-phone ").tunnel.name)
        assertEquals("203.0.113.7:51820", parseImport("\n  $conf\n").tunnel.endpoint)
    }

    @Test
    fun aVpnLinkGoesThroughTheLinkParser() {
        val link = encodeVpnLink(kotlinx.serialization.json.buildJsonObject {
            put("description", kotlinx.serialization.json.JsonPrimitive("Моя"))
            put("containers", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.buildJsonObject {
                put("container", kotlinx.serialization.json.JsonPrimitive("amnezia-awg"))
                put("awg", kotlinx.serialization.json.buildJsonObject {
                    put("last_config", kotlinx.serialization.json.JsonPrimitive("{\"config\":" + kotlinx.serialization.json.JsonPrimitive(conf) + "}"))
                })
            })))
        })
        assertEquals("Моя", parseImport(link).tunnel.name)
    }

    @Test
    fun messagesAreTheDesktops() {
        assertEquals("LNK-01: Ссылка должна начинаться с vpn://", assertThrows(VpnLinkError::class.java) { parseImport("hello") }.message)
        // A master key is not a tunnel: it goes through the SenManager, and the plain import refuses it.
        assertThrows(VpnLinkError::class.java) { parseImport("sen://AAAA") }
        assertEquals("CFG-01: В конфиге нет секций [Interface] и [Peer]", assertThrows(VpnLinkError::class.java) { parseImport("[Interface]\nAddress = 1.2.3.4/32") }.message)
    }
}
