package org.maeneko.senawg.core.sen

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.maeneko.senawg.core.config.ParsedTunnel
import org.maeneko.senawg.core.config.VpnLinkError
import org.maeneko.senawg.core.config.parseWgConfig
import org.maeneko.senawg.core.errors.ErrorCode

private val ENDPOINT = Regex("^[^\\s]+:\\d{1,5}$")
private val AWG_KEY = Regex("^[A-Za-z0-9_]{1,40}$")
private val LINE_BREAK = Regex("[\\r\\n]")

/** A JSON string, or null for anything else. */
internal fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** What JavaScript's Number.isInteger accepts: a JSON number with no fractional part (3 and 3.0 alike). */
internal fun JsonElement?.integer(): Long? {
    val p = this as? JsonPrimitive ?: return null
    if (p.isString) return null
    p.content.toLongOrNull()?.let { return it }
    val d = p.content.toDoubleOrNull() ?: return null
    return if (d.isFinite() && d == Math.floor(d) && Math.abs(d) < 9.0e15) d.toLong() else null
}

internal fun JsonElement?.finite(): Double? {
    val p = this as? JsonPrimitive ?: return null
    if (p.isString) return null
    return p.content.toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** Values end up on lines of a .conf: a line break would let the server (or whoever forged it) add keys. */
private fun clean(v: String) = !LINE_BREAK.containsMatchIn(v)

/**
 * A count from the plan, or null: a value of the wrong shape is dropped rather than failing the config, so a bad
 * limit can never break a key that otherwise works. Non-integers (NaN, Infinity, fractions) and negatives are not
 * counts.
 */
private fun count(v: JsonElement?): Long? = v.integer()?.takeIf { it >= 0 }

/**
 * The plan's end and traffic from an answer. `expires_at` is unix seconds on the wire and 0 means «no end date»;
 * the rest of the app counts time in ms, so it is converted here. Null when none of `expires_at` / `limit_bytes` /
 * `blocked` is usable: `used_bytes` alone is not a plan — a plain key's config must stay exactly what it was.
 */
private fun limitsOf(cfg: JsonObject): SenLimits? {
    val expiresAtMs = count(cfg["expires_at"])?.takeIf { it > 0 }?.times(1000)
    val limitBytes = count(cfg["limit_bytes"])
    val usedBytes = count(cfg["used_bytes"])
    val blocked = when (cfg["blocked"].string()) {
        "expired" -> BlockReason.EXPIRED
        "traffic" -> BlockReason.TRAFFIC
        "manual" -> BlockReason.MANUAL
        "api" -> BlockReason.API
        else -> null
    }
    if (expiresAtMs == null && limitBytes == null && blocked == null) return null
    return SenLimits(expiresAtMs, limitBytes, usedBytes, blocked)
}

/**
 * Shapes the answer of the subscription server into a [SenConfig], or throws with a user-readable message. The
 * signature is already checked by the time this runs; this guards the parser, not the trust.
 */
fun parseSenConfig(raw: JsonElement?): SenConfig {
    fun bad(what: String): Nothing = throw VpnLinkError(ErrorCode.KEY_03, detail = what)
    val cfg = raw as? JsonObject ?: bad("нет config")
    val rev = cfg["rev"].string()
    if (rev.isNullOrEmpty()) bad("rev")
    val serversRaw = cfg["servers"] as? JsonArray ?: bad("servers")
    val endpoints = (cfg["endpoints"] as? JsonArray)?.mapNotNull { e -> e.string()?.takeIf { ENDPOINT.matches(it) } }.orEmpty()

    val servers = serversRaw.mapIndexed { i, el ->
        val s = el as? JsonObject ?: bad("servers[$i]")
        fun need(k: String): String {
            val v = s[k].string()
            if (v.isNullOrEmpty() || !clean(v)) bad("servers[$i].$k")
            return v
        }
        val awg = LinkedHashMap<String, String>()
        if (s.containsKey("awg")) {
            val obj = s["awg"] as? JsonObject ?: bad("servers[$i].awg")
            for ((k, v) in obj) {
                val value = v.string()
                if (!AWG_KEY.matches(k) || value == null || !clean(value)) bad("servers[$i].awg.$k")
                if (value != "") awg[k] = value
            }
        }
        val dns = (s["dns"] as? JsonArray)?.mapNotNull { d -> d.string()?.takeIf { it.isNotEmpty() && clean(it) } }.orEmpty()
        SenServerConfig(
            id = s["id"].integer()?.toInt() ?: i,
            name = s["name"].string()?.takeIf { clean(it) } ?: "AmneziaWG",
            endpoint = need("endpoint"),
            serverPub = need("server_pub"),
            psk = s["psk"].string()?.takeIf { clean(it) } ?: "",
            address = need("address"),
            dns = dns,
            keepalive = s["keepalive"].string()?.takeIf { clean(it) } ?: "",
            mtu = s["mtu"].integer()?.takeIf { it > 0 }?.toInt(),
            gen = s["gen"].string() ?: "2",
            awg = awg,
        )
    }
    if (servers.map { it.id }.toSet().size != servers.size) bad("повторяющиеся id серверов")

    return SenConfig(
        rev,
        (cfg["rekey"] as? JsonPrimitive)?.let { !it.isString && it.content == "true" } == true,
        endpoints,
        servers,
        limitsOf(cfg),
    )
}

/**
 * One server of the master key as a tunnel. The text goes through parseWgConfig, as a vpn:// key's does, so the keys
 * are validated and the obfuscation parameters (2.0 and 3.1 alike) end up in the same shape. [privateKey] is the
 * device's own; the server never sends one.
 */
fun configToParsed(server: SenServerConfig, privateKey: String, name: String): ParsedTunnel {
    val iface = buildList {
        add("PrivateKey = $privateKey")
        add("Address = ${server.address}")
        if (server.dns.isNotEmpty()) add("DNS = ${server.dns.joinToString(", ")}")
        server.awg.forEach { (k, v) -> add("$k = $v") }
    }
    val peer = buildList {
        add("PublicKey = ${server.serverPub}")
        if (server.psk.isNotEmpty()) add("PresharedKey = ${server.psk}")
        add("AllowedIPs = 0.0.0.0/0, ::/0")
        add("Endpoint = ${server.endpoint}")
        if (server.keepalive.isNotEmpty()) add("PersistentKeepalive = ${server.keepalive}")
    }
    return parseWgConfig("[Interface]\n${iface.joinToString("\n")}\n\n[Peer]\n${peer.joinToString("\n")}\n", name = name, mtu = server.mtu)
}
