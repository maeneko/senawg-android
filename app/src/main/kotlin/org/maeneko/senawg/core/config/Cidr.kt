package org.maeneko.senawg.core.config

import java.net.InetAddress

/** True when [ip] lies inside one of [allowed] (CIDR networks or bare addresses, either family). */
fun allowedCovers(allowed: List<String>, ip: String): Boolean {
    val target = literal(ip) ?: return false
    return allowed.any { entry ->
        val slash = entry.indexOf('/')
        val net = literal(if (slash < 0) entry else entry.substring(0, slash)) ?: return@any false
        if (net.size != target.size) return@any false
        val prefix = if (slash < 0) net.size * 8 else entry.substring(slash + 1).toIntOrNull() ?: return@any false
        if (prefix !in 0..net.size * 8) return@any false
        (0 until prefix).all { bit -> bitAt(net, bit) == bitAt(target, bit) }
    }
}

private fun bitAt(bytes: ByteArray, bit: Int): Int = (bytes[bit / 8].toInt() shr (7 - bit % 8)) and 1

/** The bytes of an IP literal; null for anything else, so a host name is never looked up here. */
private fun literal(text: String): ByteArray? {
    val t = text.trim()
    if (t.isEmpty() || !(isIpv4(t) || (':' in t && t.all { it in "0123456789abcdefABCDEF:." }))) return null
    return try { InetAddress.getByName(t).address } catch (_: Exception) { null }
}
