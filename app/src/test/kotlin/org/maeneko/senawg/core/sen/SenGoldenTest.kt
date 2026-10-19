package org.maeneko.senawg.core.sen

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maeneko.senawg.core.config.ParsedTunnel
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.VpnLinkError
import org.maeneko.senawg.core.config.toHex

/** The sen section of golden.json: what the desktop's senLink.ts, config.ts and account.ts answer, byte for byte. */
class SenGoldenTest {
    private val sen: JsonObject = Json.parseToJsonElement(
        javaClass.classLoader!!.getResourceAsStream("golden.json")!!.readBytes().toString(Charsets.UTF_8),
    ).jsonObject["sen"]!!.jsonObject
    private val json = Json { explicitNulls = false }

    private fun JsonObject.obj(k: String) = this[k]!!.jsonObject
    private fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun outcome(expected: JsonObject, label: String, run: () -> JsonElement) {
        val actual = try {
            buildJsonObject { put("ok", run()) }
        } catch (e: SenLinkError) {
            buildJsonObject { put("error", e.message) }
        } catch (e: VpnLinkError) {
            buildJsonObject { put("error", e.message) }
        }
        assertEquals(label, expected, actual)
    }

    private fun SenLink.toJson() = buildJsonObject {
        put("tls", tls)
        put("addrs", buildJsonArray { addrs.forEach { add(buildJsonObject { put("host", it.host); put("port", it.port) }) } })
        put("secret", secret.toHex())
        put("signPub", signPub.toHex())
        put("tlsPin", tlsPin?.toHex()?.let { JsonPrimitive(it) } ?: JsonNull)
        put("name", name)
        put("login", login?.let { JsonPrimitive(it) } ?: JsonNull)
    }

    private fun SenConfig.toJson() = buildJsonObject {
        put("rev", rev)
        put("rekey", rekey)
        put("endpoints", buildJsonArray { endpoints.forEach { add(JsonPrimitive(it)) } })
        put("servers", buildJsonArray {
            servers.forEach { s ->
                add(buildJsonObject {
                    put("id", s.id)
                    put("name", s.name)
                    put("endpoint", s.endpoint)
                    put("server_pub", s.serverPub)
                    put("psk", s.psk)
                    put("address", s.address)
                    put("dns", buildJsonArray { s.dns.forEach { add(JsonPrimitive(it)) } })
                    put("keepalive", s.keepalive)
                    s.mtu?.let { put("mtu", it) }
                    put("gen", s.gen)
                    put("awg", buildJsonObject { s.awg.forEach { (k, v) -> put(k, v) } })
                })
            }
        })
    }

    private fun ParsedTunnel.toJson(): JsonElement = buildJsonObject {
        put("tunnel", json.encodeToJsonElement(Tunnel.serializer(), tunnel.copy(id = "")))
        put("secrets", json.encodeToJsonElement(TunnelSecrets.serializer(), secrets))
    }

    @Test
    fun links() {
        for ((name, case) in sen.obj("links")) {
            val c = case.jsonObject
            outcome(c.obj("result"), "link $name") { decodeSenLink(c.str("input")).toJson() }
        }
    }

    @Test
    fun configs() {
        val privateKey = Base64.getEncoder().encodeToString(ByteArray(32) { 3 })
        for ((name, case) in sen.obj("configs")) {
            val c = case.jsonObject
            var parsed: SenConfig? = null
            outcome(c.obj("result"), "config $name") { parseSenConfig(c["input"]).also { parsed = it }.toJson() }
            // Each server as a tunnel, through the same .conf parser as a vpn:// key.
            val tunnels = c["tunnels"]!!.jsonArray
            assertEquals("tunnels of $name", tunnels.size, parsed?.servers?.size ?: 0)
            parsed?.servers?.forEachIndexed { i, s ->
                outcome(tunnels[i].jsonObject, "config $name tunnel $i") { configToParsed(s, privateKey, "Key · ${s.name}").toJson() }
            }
        }
    }

    @Test
    fun signatures() {
        val seed = hex(sen.str("seedHex"))
        val b64 = Base64.getUrlEncoder().withoutPadding()
        for (c in sen["signatures"]!!.jsonArray) {
            val o = c.jsonObject
            val message = requestSigString(o.str("method"), o.str("path"), o["ts"]!!.jsonPrimitive.long, o.str("body").toByteArray())
            assertEquals(o.str("message"), message)
            assertEquals(o.str("sig"), b64.encodeToString(JvmSenCrypto.ed25519Sign(seed, message.toByteArray())))
        }
    }

    @Test
    fun signingKeyMatches() {
        assertEquals(sen.str("signPubHex"), JvmSenCrypto.ed25519Public(hex(sen.str("seedHex"))).toHex())
    }

    @Test
    fun responses() {
        val pub = hex(sen.str("signPubHex"))
        for ((name, case) in sen.obj("responses")) {
            val c = case.jsonObject
            fun field(k: String): Any? = c[k]!!.let { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: it }
            assertEquals("response $name", c["valid"]!!.jsonPrimitive.boolean, verifyResponse(JvmSenCrypto, field("body"), field("sig"), pub))
        }
    }

    @Test
    fun accounts() {
        for (c in sen["accounts"]!!.jsonArray) {
            val o = c.jsonObject
            assertEquals(o.str("name"), accountName(o.str("login")))
            assertEquals(o["token"]!!.jsonPrimitive.boolean, hasAccessToken(o.str("login")))
        }
        assertTrue(sen["accounts"]!!.jsonArray.isNotEmpty())
    }
}
