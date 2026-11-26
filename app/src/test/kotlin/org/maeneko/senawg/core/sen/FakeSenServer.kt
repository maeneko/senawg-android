package org.maeneko.senawg.core.sen

import java.util.Base64
import java.util.zip.CRC32
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.maeneko.senawg.core.config.ParsedTunnel
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets

private val url64 = Base64.getUrlEncoder().withoutPadding()
private val std64 = Base64.getEncoder()

fun key32(n: Int): String = std64.encodeToString(ByteArray(32) { n.toByte() })

/** A sen:// link as the panel builds it (docs/sen-link.md): plain HTTP unless [tlsPin] is given. */
fun buildLink(addrs: List<SenAddr>, secret: ByteArray, signPub: ByteArray, name: String, tlsPin: ByteArray? = null, login: String? = null): String {
    val body = java.io.ByteArrayOutputStream()
    body.write(1)
    body.write(if (tlsPin != null) 1 else 0)
    body.write(addrs.size)
    for (a in addrs) {
        body.write(4)
        a.host.split('.').forEach { body.write(it.toInt()) }
        body.write(a.port shr 8)
        body.write(a.port and 0xff)
    }
    body.write(secret)
    body.write(signPub)
    if (tlsPin != null) body.write(tlsPin)
    val n = name.toByteArray()
    body.write(n.size)
    body.write(n)
    val bytes = body.toByteArray()
    val crc = CRC32().apply { update(bytes) }.value
    val all = bytes + byteArrayOf((crc shr 24).toByte(), (crc shr 16).toByte(), (crc shr 8).toByte(), crc.toByte())
    return "sen://" + url64.encodeToString(all) + (login?.let { "#$it" } ?: "")
}

class FakeDevice(val id: Int, val authPub: ByteArray, var wgPub: String, val name: String, val platform: String, val version: String) {
    var lastTs = 0L
}

/** The server of /sub/v1, in memory: it signs its answers, checks the device's signatures and refuses a repeated ts, as the real one. */
class FakeSenServer(
    private val crypto: SenCrypto = JvmSenCrypto,
    /** A second key in one test needs its own server; the link carries the address. */
    port: Int = 40123,
    secretSeed: Byte = 0x11,
) : SenTransport {
    val signSeed = ByteArray(32) { 5 }
    val signPub = crypto.ed25519Public(signSeed)
    val secret = ByteArray(16) { secretSeed }
    val addr = SenAddr("203.0.113.7", port)

    var rev = "r1"
    var limit = 3
    var serverNames = listOf("Германия")
    var psk = key32(4)

    /** Fields added to the config answer, for the plan's limits. */
    var configExtra: Map<String, JsonElement> = emptyMap()

    /** Devices to be told to rekey on their next config request. */
    val rekeyRequests = HashSet<Int>()
    val devices = LinkedHashMap<Int, FakeDevice>()
    val gone = HashSet<Int>()
    private var nextDevice = 1

    /** "METHOD path" of every request that reached the server, in order. */
    val requests = ArrayList<String>()

    /** Addresses reached, to see the fallback order. */
    val reached = ArrayList<SenAddr>()
    var down = false

    /** Answers with a signature from another key / a body of another request, for the client to refuse. */
    var badSignature = false
    var echoOffset = 0L
    var failRegisterConfig = false

    /** How long the config answer takes: a refresh that is under way while another caller arrives. */
    var configDelayMs = 0L

    fun link(login: String? = null, name: String = "Семья") = buildLink(listOf(addr), secret, signPub, name, login = login)

    private fun configJson(dev: FakeDevice): JsonObject = buildJsonObject {
        put("rev", rev)
        if (dev.id in rekeyRequests) put("rekey", true)
        put("endpoints", buildJsonArray { add(JsonPrimitive("${addr.host}:${addr.port}")) })
        for ((k, v) in configExtra) put(k, v)
        put("servers", buildJsonArray {
            serverNames.forEachIndexed { i, n ->
                add(buildJsonObject {
                    put("id", i)
                    put("name", n)
                    put("endpoint", "203.0.113.7:${47619 + i}")
                    put("server_pub", key32(2))
                    put("psk", psk)
                    put("address", "10.9.0.${dev.id}/32")
                    put("dns", buildJsonArray { add(JsonPrimitive("1.1.1.1")) })
                    put("keepalive", "25")
                    put("mtu", 1376)
                    put("gen", "3.1")
                    put("awg", buildJsonObject { put("Jc", "4"); put("Jmin", "40"); put("Jmax", "70"); put("S1", "0"); put("S2", "0"); put("H1", "1"); put("H2", "2"); put("H3", "3"); put("H4", "4") })
                })
            }
        })
    }

    private fun reply(status: Int, headers: Map<String, String>, payload: JsonObject, device: Int? = null): RawResponse {
        val echo = LinkedHashMap<String, JsonElement>()
        headers["X-Sen-Device"]?.toLongOrNull()?.let { echo["device"] = JsonPrimitive(it) }
        headers["X-Sen-Ts"]?.toLongOrNull()?.let { echo["ts"] = JsonPrimitive(it + echoOffset) }
        // The fields of the answer win over the echo: register's device is the new one.
        val body = Json.encodeToString(JsonElement.serializer(), JsonObject(echo + payload))
        val seed = if (badSignature) ByteArray(32) { 9 } else signSeed
        val sig = url64.encodeToString(crypto.ed25519Sign(seed, body.toByteArray()))
        return RawResponse(status, Json.encodeToString(JsonElement.serializer(), buildJsonObject { put("body", body); put("sig", sig) }))
    }

    private fun err(status: Int, headers: Map<String, String>, code: String) = reply(status, headers, buildJsonObject { put("error", code) })

    override suspend fun send(server: SenServer, addr: SenAddr, method: String, path: String, headers: Map<String, String>, payload: ByteArray, timeoutMs: Int): RawResponse {
        reached += addr
        if (down || addr != this.addr) throw SenError(SenErrorCode.NETWORK, "connect failed")
        requests += "$method $path"
        val body = if (payload.isEmpty()) JsonObject(emptyMap()) else Json.parseToJsonElement(payload.toString(Charsets.UTF_8)).jsonObject
        fun field(k: String) = body[k]?.jsonPrimitive?.content

        if (path == "/sub/v1/peek") {
            if (field("sub") != url64.encodeToString(secret)) return err(404, headers, "not_found")
            return reply(200, headers, buildJsonObject { put("devices", devices.size); put("device_limit", limit) })
        }
        if (path == "/sub/v1/register") {
            if (field("sub") != url64.encodeToString(secret)) return err(404, headers, "not_found")
            val authPub = Base64.getUrlDecoder().decode(field("auth_pub"))
            val ts = headers["X-Sen-Ts"]!!.toLong()
            val sig = Base64.getUrlDecoder().decode(headers["X-Sen-Sig"]!!)
            if (!crypto.ed25519Verify(authPub, requestSigString(method, path, ts, payload).toByteArray(), sig)) return err(401, headers, "unauthorized")
            if (devices.size >= limit) return err(403, headers, "device_limit")
            val dev = FakeDevice(nextDevice++, authPub, field("pub_key")!!, field("device_name")!!, field("platform")!!, field("version")!!)
            dev.lastTs = ts
            devices[dev.id] = dev
            if (failRegisterConfig) return reply(200, headers, buildJsonObject { put("device", dev.id); put("config", buildJsonObject { put("rev", "") }) })
            return reply(200, headers, buildJsonObject {
                put("device", dev.id)
                put("devices", devices.size)
                put("device_limit", limit)
                put("config", configJson(dev))
            })
        }

        val id = headers["X-Sen-Device"]?.toIntOrNull() ?: return err(401, headers, "unauthorized")
        if (id in gone) return err(410, headers, "revoked")
        val dev = devices[id] ?: return err(401, headers, "unauthorized")
        val ts = headers["X-Sen-Ts"]?.toLongOrNull() ?: return err(401, headers, "unauthorized")
        val sig = runCatching { Base64.getUrlDecoder().decode(headers["X-Sen-Sig"]) }.getOrNull() ?: return err(401, headers, "unauthorized")
        if (!crypto.ed25519Verify(dev.authPub, requestSigString(method, path, ts, payload).toByteArray(), sig) || ts <= dev.lastTs) return err(401, headers, "unauthorized")
        dev.lastTs = ts

        return when ("$method $path") {
            "GET /sub/v1/config" -> {
                if (configDelayMs > 0) delay(configDelayMs)
                reply(200, headers, buildJsonObject { put("config", configJson(dev)) })
            }
            "POST /sub/v1/rekey" -> {
                dev.wgPub = field("pub_key")!!
                rekeyRequests -= dev.id
                reply(200, headers, buildJsonObject { put("config", configJson(dev)) })
            }
            "GET /sub/v1/devices" -> reply(200, headers, buildJsonObject {
                put("device_limit", limit)
                put("devices", buildJsonArray {
                    devices.values.forEach {
                        add(buildJsonObject {
                            put("id", it.id); put("name", it.name); put("platform", it.platform); put("version", it.version)
                            put("created_at", 1_700_000_000); put("last_seen", if (it.lastTs > 0) JsonPrimitive(it.lastTs) else JsonNull)
                            put("current", it.id == id)
                        })
                    }
                })
            })
            "DELETE /sub/v1/device" -> {
                devices.remove(id)
                reply(200, headers, buildJsonObject { put("ok", true) })
            }
            else -> err(404, headers, "not_found")
        }
    }
}

class MemorySecrets : SenSecrets {
    val map = LinkedHashMap<String, TunnelSecrets>()
    override fun get(id: String) = map[id]
    override fun put(id: String, secrets: TunnelSecrets) { map[id] = secrets }
    override fun remove(id: String) { map.remove(id) }
}

class MemoryTunnels(private val secrets: MemorySecrets) : SenTunnels {
    val tunnels = ArrayList<Tunnel>()
    override fun list(): List<Tunnel> = tunnels.toList()
    override fun add(parsed: ParsedTunnel): Tunnel {
        secrets.put(parsed.tunnel.id, parsed.secrets)
        tunnels += parsed.tunnel
        return parsed.tunnel
    }
    override fun update(tunnel: Tunnel, secrets: TunnelSecrets?) {
        if (secrets != null) this.secrets.put(tunnel.id, secrets)
        val i = tunnels.indexOfFirst { it.id == tunnel.id }
        tunnels[i] = tunnel
    }
    override fun remove(id: String) {
        tunnels.removeAll { it.id == id }
        secrets.remove(id)
    }
}

class MemorySubscriptions : SubscriptionStore {
    val subs = LinkedHashMap<String, Subscription>()
    var kept = emptyList<String>()
    override fun list() = subs.values.toList()
    override fun save(sub: Subscription) { subs[sub.id] = sub }
    override fun delete(id: String) { subs.remove(id) }
    override fun accounts() = kept
    override fun saveAccounts(logins: List<String>) { kept = logins.distinct() }
}

class FakeControl : TunnelControl {
    val active = HashSet<String>()
    val disconnected = ArrayList<String>()
    val forgotten = ArrayList<String>()
    var reconnects = 0

    /** A tunnel that does not go down when asked (a connect is under way). */
    var stuck = false
    override fun isActive(id: String) = id in active
    override suspend fun connect(id: String) { active += id }
    override suspend fun disconnect(id: String) { if (!stuck) active -= id; disconnected += id }
    override suspend fun reconnect() { reconnects++ }
    override fun forget(id: String) { forgotten += id }
}
