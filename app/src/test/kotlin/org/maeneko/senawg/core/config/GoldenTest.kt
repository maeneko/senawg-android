package org.maeneko.senawg.core.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maeneko.senawg.core.errors.AppError

/**
 * The desktop's pure logic is the reference: golden.json is written by awg-test's scripts/dump-golden.mjs from
 * the TypeScript code, and every Kotlin port has to give the same answer to the same input.
 */
class GoldenTest {
    private val golden: JsonObject = Json.parseToJsonElement(
        javaClass.classLoader!!.getResourceAsStream("golden.json")!!.readBytes().toString(Charsets.UTF_8),
    ).jsonObject
    private val json = Json { explicitNulls = false }

    private fun section(name: String) = golden[name]!!.jsonObject
    private fun JsonObject.obj(k: String) = this[k]!!.jsonObject
    private fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content

    /** What the desktop returned: {ok: …} or {error: message}. */
    private fun expectOutcome(label: String, expected: JsonObject, run: () -> JsonElement) {
        val actual = try {
            buildJsonObject { put("ok", run()) }
        } catch (e: AppError) {
            buildJsonObject { put("error", e.message) }
        } catch (e: IllegalArgumentException) {
            buildJsonObject { put("error", e.message) }
        }
        assertEquals(label, expected, actual)
    }

    private fun ParsedTunnel.toJson(): JsonElement = buildJsonObject {
        put("tunnel", json.encodeToJsonElement(Tunnel.serializer(), tunnel.copy(id = "")))
        put("secrets", json.encodeToJsonElement(TunnelSecrets.serializer(), secrets))
    }

    @Test
    fun confs() {
        for ((name, case) in section("confs")) {
            val c = case.jsonObject
            expectOutcome("conf $name", c.obj("result")) { parseWgConfig(c.str("input"), name = "Conf", dns = listOf("8.8.8.8")).toJson() }
        }
    }

    @Test
    fun vpnLinks() {
        for ((name, case) in section("links")) {
            val c = case.jsonObject
            val override = c["name"]?.jsonPrimitive?.contentOrNull
            expectOutcome("link $name", c.obj("result")) { parseVpnLink(c.str("input"), override).toJson() }
        }
    }

    @Test
    fun uapiBodiesAndVersions() {
        val uapi = section("uapi")
        assertTrue("some cases", uapi.size > 8)
        for ((name, case) in uapi) {
            val c = case.jsonObject
            val text = section("confs").obj(name).str("input")
            val (tunnel, secrets) = parseWgConfig(text, name = "Conf")
            assertEquals("uapi $name", c.str("body"), buildUapiSet(tunnel, secrets, c.str("endpointIp")))
            val expectedVersion = c.str("version")
            val actual = detectAwgVersion(tunnel.awg)
            assertEquals("version $name", expectedVersion, if (actual == AwgVersion.V3_1) "3.1" else when (actual) {
                AwgVersion.WIREGUARD -> "wireguard"
                AwgVersion.LEGACY -> "legacy"
                AwgVersion.V2 -> "2.0"
                else -> "3.0"
            })
        }
    }

    @Test
    fun stats() {
        for (case in golden["stats"]!!.jsonArray) {
            val c = case.jsonObject
            val r = c.obj("result")
            val s = parseStats(c.str("input"))
            assertEquals(r["rxBytes"]!!.jsonPrimitive.long, s.rxBytes)
            assertEquals(r["txBytes"]!!.jsonPrimitive.long, s.txBytes)
            assertEquals(r["lastHandshakeSec"]!!.jsonPrimitive.long, s.lastHandshakeSec)
        }
    }

    @Test
    fun handshakeFreshness() {
        for (case in golden["handshake"]!!.jsonArray) {
            val c = case.jsonObject
            val stats = TunnelStats(lastHandshakeSec = c["lastHandshakeSec"]!!.jsonPrimitive.long)
            assertEquals(c.toString(), c["fresh"]!!.jsonPrimitive.boolean, isHandshakeFresh(stats, c["nowSec"]!!.jsonPrimitive.long))
        }
    }

    @Test
    fun endpointsAndKeys() {
        for (case in golden["endpoints"]!!.jsonArray) {
            val c = case.jsonObject
            expectOutcome("endpoint ${c.str("input")}", c.obj("result")) {
                val (host, port) = splitEndpoint(c.str("input"))
                buildJsonObject { put("host", host); put("port", port) }
            }
        }
        for (case in golden["keys"]!!.jsonArray) {
            val c = case.jsonObject
            expectOutcome("key ${c.str("input")}", c.obj("result")) { JsonPrimitive(base64ToHex(c.str("input"))) }
        }
    }

    @Test
    fun redaction() {
        for (case in golden["redact"]!!.jsonArray) {
            val c = case.jsonObject
            assertEquals(c.str("input"), c.str("result"), redact(c.str("input")))
        }
    }

    @Test
    fun ping() {
        val p = golden.obj("ping")
        assertEquals(p["query"]!!.jsonArray.map { it.jsonPrimitive.int.toByte() }, buildDnsQuery(0x1234, "abcd1234").toList())
        for (case in p["targets"]!!.jsonArray) {
            val c = case.jsonObject
            assertEquals(c.toString(), c["result"]!!.jsonArray.map { it.jsonPrimitive.content }, pingTargets(c["dns"]!!.jsonArray.map { it.jsonPrimitive.content }))
        }
        for (case in p["best"]!!.jsonArray) {
            val c = case.jsonObject
            val samples = c["samples"]!!.jsonArray.map { if (it is JsonNull) null else it.jsonPrimitive.double }
            assertEquals(c.toString(), c["result"]!!.jsonPrimitive.contentOrNull?.toInt(), best(samples))
        }
    }

    @Test
    fun linkRoundTrip() {
        val config = buildJsonObject { put("a", "1") }
        assertEquals(config, decodeVpnLink(encodeVpnLink(config)))
    }
}
