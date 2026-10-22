package org.maeneko.senawg.core.config

import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import org.maeneko.senawg.core.errors.ErrorCode

/** Section → its key/value maps in file order; section names and keys are lowercased. */
typealias Ini = Map<String, List<Map<String, String>>>

private val SECTION = Regex("^\\[(.+)]$")

private fun String.jsTrim(): String = trim { it.isWhitespace() || it == '\uFEFF' }

/** Minimal INI reader for WireGuard configs. */
fun parseIni(text: String): Ini {
    val out = LinkedHashMap<String, MutableList<MutableMap<String, String>>>()
    var current: MutableMap<String, String>? = null
    for (rawLine in text.split(Regex("\r?\n"))) {
        val line = rawLine.jsTrim()
        if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
        val section = SECTION.matchEntire(line)
        if (section != null) {
            current = LinkedHashMap()
            out.getOrPut(section.groupValues[1].jsTrim().lowercase()) { mutableListOf() }.add(current)
            continue
        }
        val eq = line.indexOf('=')
        if (eq == -1 || current == null) continue
        current[line.substring(0, eq).jsTrim().lowercase()] = line.substring(eq + 1).jsTrim()
    }
    return out
}

private fun list(v: String?): List<String> = v?.split(',')?.map { it.jsTrim() }?.filter { it.isNotEmpty() } ?: emptyList()

private val INT_PREFIX = Regex("^\\s*([+-]?\\d+)")

/** JavaScript's Number.parseInt(v, 10): the leading digits count, the rest is ignored. */
internal fun jsInt(v: String?, fallback: Int): Int =
    INT_PREFIX.find(v ?: "")?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())?.toInt() ?: fallback

fun parseWgConfig(iniText: String, name: String, dns: List<String> = emptyList(), mtu: Int? = null): ParsedTunnel {
    val ini = parseIni(iniText)
    val iface = ini["interface"]?.firstOrNull()
    val peer = ini["peer"]?.firstOrNull()
    if (iface == null || peer == null) throw VpnLinkError(ErrorCode.CFG_01)

    val privateKey = iface["privatekey"]?.takeIf { it.isNotEmpty() } ?: throw VpnLinkError(ErrorCode.CFG_02, mapOf("field" to "приватного ключа клиента"))
    val peerPublicKey = peer["publickey"]?.takeIf { it.isNotEmpty() } ?: throw VpnLinkError(ErrorCode.CFG_02, mapOf("field" to "публичного ключа сервера"))
    val endpoint = peer["endpoint"]?.takeIf { it.isNotEmpty() } ?: throw VpnLinkError(ErrorCode.CFG_02, mapOf("field" to "адреса сервера (Endpoint)"))
    val address = iface["address"]?.takeIf { it.isNotEmpty() } ?: throw VpnLinkError(ErrorCode.CFG_02, mapOf("field" to "адреса клиента (Address)"))

    try {
        base64ToHex(privateKey)
        base64ToHex(peerPublicKey)
        peer["presharedkey"]?.takeIf { it.isNotEmpty() }?.let { base64ToHex(it) }
    } catch (_: Exception) {
        throw VpnLinkError(ErrorCode.CFG_03, mapOf("key" to "Ключ"), "ожидается base64 на 32 байта")
    }

    val extra = LinkedHashMap<String, String>()
    for ((k, v) in iface) {
        // Both CamelCase (.conf) and snake_case spellings are accepted; stored under the UAPI name.
        val uapiKey = AWG_EXTRA_KEYS[k.replace("_", "")]
        if (uapiKey != null && v != "") extra[uapiKey] = v
    }
    extra["header_protection_key"]?.takeIf { it.isNotEmpty() }?.let {
        try {
            base64ToHex(it)
        } catch (_: Exception) {
            throw VpnLinkError(ErrorCode.CFG_03, mapOf("key" to "HeaderProtectionKey"), "ожидается base64 на 32 байта")
        }
    }

    val awg = AwgParams(
        jc = jsInt(iface["jc"], 0), jmin = jsInt(iface["jmin"], 0), jmax = jsInt(iface["jmax"], 0),
        s1 = jsInt(iface["s1"], 0), s2 = jsInt(iface["s2"], 0),
        h1 = iface["h1"] ?: "1", h2 = iface["h2"] ?: "2", h3 = iface["h3"] ?: "3", h4 = iface["h4"] ?: "4",
        extra = extra,
    )

    val ifaceDns = list(iface["dns"])
    val ifaceMtu = if (!iface["mtu"].isNullOrEmpty()) jsInt(iface["mtu"], 0) else mtu
    val keepalive = peer["persistentkeepalive"]?.takeIf { it.isNotEmpty() }?.let { jsInt(it, 0) }
    val allowed = list(peer["allowedips"]).ifEmpty { listOf("0.0.0.0/0", "::/0") }

    return ParsedTunnel(
        Tunnel(
            id = UUID.randomUUID().toString(),
            name = name,
            endpoint = endpoint,
            address = address,
            dns = ifaceDns.ifEmpty { dns },
            mtu = ifaceMtu?.takeIf { it != 0 },
            allowedIps = allowed,
            peerPublicKey = peerPublicKey,
            keepalive = keepalive,
            awg = awg,
        ),
        TunnelSecrets(privateKey, peer["presharedkey"]?.takeIf { it.isNotEmpty() }),
    )
}

/** The `last_config` of the first value that has one; null when it is not readable JSON (the next container is tried). */
private fun findLastConfig(container: JsonObject): JsonElement? {
    for (value in container.values) {
        if (value is JsonObject && "last_config" in value) {
            val raw = value["last_config"]
            val parsed = try {
                if (raw is JsonPrimitive && raw.isString) Json.parseToJsonElement(raw.content) else raw
            } catch (_: Exception) {
                return null
            }
            if (parsed is JsonObject || parsed is JsonArray) return parsed
        }
    }
    return null
}

private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** vpn:// link → tunnel plus its secrets. Throws VpnLinkError with a message for the user. */
fun parseVpnLink(link: String, nameOverride: String? = null): ParsedTunnel {
    val root = decodeVpnLink(link)
    val containers = (root["containers"] as? JsonArray)?.map { it as? JsonObject ?: JsonObject(emptyMap()) } ?: emptyList()
    if (containers.isEmpty()) throw VpnLinkError(ErrorCode.CFG_04)

    fun isAwg(c: JsonObject) = c["container"].string()?.lowercase()?.contains("awg") ?: false
    val preferred = root["defaultContainer"].string()
    val ordered = containers.filter { it["container"].string() == preferred && isAwg(it) } +
        containers.filter { isAwg(it) && it["container"].string() != preferred }

    var lastConfig: JsonElement? = null
    for (c in ordered) {
        lastConfig = findLastConfig(c)
        if (lastConfig != null) break
    }
    if (lastConfig == null) throw VpnLinkError(ErrorCode.CFG_05)
    val last = lastConfig as? JsonObject ?: JsonObject(emptyMap())

    val dns1 = root["dns1"].string() ?: ""
    val dns2 = root["dns2"].string() ?: ""
    val ini = last["config"].string() ?: ""
    if (ini.isEmpty()) throw VpnLinkError(ErrorCode.CFG_06)

    val resolved = ini.replace("\$PRIMARY_DNS", dns1).replace("\$SECONDARY_DNS", dns2)
    val hostName = root["hostName"].string() ?: ""
    val description = root["description"].string()?.jsTrim() ?: ""

    val mtuPrimitive = last["mtu"] as? JsonPrimitive
    val mtu = mtuPrimitive?.contentOrNull?.let { jsInt(it, 0) }?.takeIf { it != 0 }

    return parseWgConfig(
        resolved,
        name = nameOverride?.jsTrim()?.takeIf { it.isNotEmpty() } ?: description.ifEmpty { hostName.ifEmpty { "AmneziaWG" } },
        dns = listOf(dns1, dns2).filter { it.isNotEmpty() },
        mtu = mtu,
    )
}
