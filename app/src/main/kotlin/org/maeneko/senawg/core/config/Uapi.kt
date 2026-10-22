package org.maeneko.senawg.core.config

import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode

/**
 * Builds the `set=1` UAPI body. Order matters: device keys (private key, obfuscation) first, then the peer.
 * Keys are hex, everything is lowercase. Same lines as the desktop's buildUapiSet.
 */
fun buildUapiSet(tunnel: Tunnel, secrets: TunnelSecrets, endpointIp: String): String {
    val awg = tunnel.awg
    val lines = mutableListOf("set=1", "private_key=${base64ToHex(secrets.privateKey)}", "replace_peers=true")

    listOf("jc" to awg.jc, "jmin" to awg.jmin, "jmax" to awg.jmax, "s1" to awg.s1, "s2" to awg.s2)
        .forEach { (key, value) -> if (value > 0) lines += "$key=$value" }

    listOf(awg.h1, awg.h2, awg.h3, awg.h4).forEachIndexed { i, value ->
        if (value != (i + 1).toString()) lines += "h${i + 1}=$value"
    }
    for ((key, value) in awg.extra) {
        if (value.isEmpty()) continue
        // Amnezia writes the switches as on/off, which the daemon's ParseBool rejects; off is its default.
        if (key in AWG_TOGGLES) {
            if (awgToggleOn(value)) lines += "$key=1"
            continue
        }
        // Base64 in .conf like every other WireGuard key; the daemon parses it as hex.
        lines += "$key=${if (key == "header_protection_key") base64ToHex(value) else value}"
    }

    lines += "public_key=${base64ToHex(tunnel.peerPublicKey)}"
    secrets.presharedKey?.takeIf { it.isNotEmpty() }?.let { lines += "preshared_key=${base64ToHex(it)}" }
    lines += "endpoint=${formatEndpoint(endpointIp, splitEndpoint(tunnel.endpoint).second)}"
    tunnel.keepalive?.takeIf { it != 0 }?.let { lines += "persistent_keepalive_interval=$it" }
    lines += "replace_allowed_ips=true"
    tunnel.allowedIps.forEach { lines += "allowed_ip=$it" }

    return lines.joinToString("\n") + "\n\n"
}

private val V6_ENDPOINT = Regex("^\\[(.+)]:(\\d+)$")

/** `host:port` or `[v6]:port` → (host, port). */
fun splitEndpoint(endpoint: String): Pair<String, String> {
    V6_ENDPOINT.matchEntire(endpoint)?.let { return it.groupValues[1] to it.groupValues[2] }
    val idx = endpoint.lastIndexOf(':')
    if (idx == -1) throw AppError(ErrorCode.CFG_07, detail = endpoint)
    return endpoint.substring(0, idx) to endpoint.substring(idx + 1)
}

private fun formatEndpoint(ip: String, port: String) = if (':' in ip) "[$ip]:$port" else "$ip:$port"

class UapiDump(val device: Map<String, String>, val peers: List<Map<String, String>>)

fun parseUapi(response: String): UapiDump {
    val device = LinkedHashMap<String, String>()
    val peers = mutableListOf<MutableMap<String, String>>()
    var peer: MutableMap<String, String>? = null
    for (line in response.split('\n')) {
        val eq = line.indexOf('=')
        if (eq == -1) continue
        val key = line.substring(0, eq)
        val value = line.substring(eq + 1)
        if (key == "public_key") {
            peer = linkedMapOf("public_key" to value)
            peers += peer
        } else if (peer != null) {
            peer[key] = value
        } else {
            device[key] = value
        }
    }
    return UapiDump(device, peers)
}

/** A `get=1` response → the counters the UI shows. */
fun parseStats(response: String): TunnelStats {
    val peer = parseUapi(response).peers.firstOrNull()
    return TunnelStats(
        rxBytes = peer?.get("rx_bytes")?.toLongOrNull() ?: 0,
        txBytes = peer?.get("tx_bytes")?.toLongOrNull() ?: 0,
        lastHandshakeSec = peer?.get("last_handshake_time_sec")?.toLongOrNull() ?: 0,
    )
}

/** WireGuard rekeys about every 2 minutes; a handshake older than this means the peer is not answering. */
const val FRESH_HANDSHAKE_SEC = 180

fun isHandshakeFresh(stats: TunnelStats, nowSec: Long = System.currentTimeMillis() / 1000): Boolean =
    stats.lastHandshakeSec > 0 && nowSec - stats.lastHandshakeSec < FRESH_HANDSHAKE_SEC
