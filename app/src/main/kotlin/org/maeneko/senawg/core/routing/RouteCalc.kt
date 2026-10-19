package org.maeneko.senawg.core.routing

import java.math.BigInteger
import java.net.InetAddress
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Which destinations the system sends into the tunnel, as the engine states it (engine/mobile/router.go): [full] means everything
 * but [exclude], otherwise only [include]; in the first case [include] are networks inside an excluded one that go in after all.
 */
@Serializable
data class RouteSpec(val full: Boolean = false, val include: List<String> = emptyList(), val exclude: List<String> = emptyList())

private val SPEC_JSON = Json { ignoreUnknownKeys = true; coerceInputValues = true }

fun parseRouteSpec(json: String): RouteSpec = SPEC_JSON.decodeFromString(RouteSpec.serializer(), json)

/** One network, as the routing code needs it: an address number, a prefix length and the family. */
class Net(val ip: BigInteger, val bits: Int, val v6: Boolean) {
    private val width get() = if (v6) 128 else 32

    /** True when [other] lies inside this network (or is it). */
    fun covers(other: Net): Boolean {
        if (v6 != other.v6 || bits > other.bits) return false
        val shift = width - bits
        return ip.shiftRight(shift) == other.ip.shiftRight(shift)
    }

    fun halves(): Pair<Net, Net> {
        val low = Net(ip, bits + 1, v6)
        val high = Net(ip.or(BigInteger.ONE.shiftLeft(width - bits - 1)), bits + 1, v6)
        return low to high
    }

    val address: String
        get() {
            val bytes = ByteArray(width / 8)
            val raw = ip.toByteArray()
            // BigInteger's byte array is signed and as short as it can be: right-align it.
            for (i in raw.indices) {
                val at = bytes.size - raw.size + i
                if (at >= 0) bytes[at] = raw[i]
            }
            if (!v6) return InetAddress.getByAddress(bytes).hostAddress!!
            return compressV6(IntArray(8) { (bytes[it * 2].toInt() and 0xff shl 8) or (bytes[it * 2 + 1].toInt() and 0xff) })
        }

    override fun toString() = "$address/$bits"
    override fun equals(other: Any?) = other is Net && ip == other.ip && bits == other.bits && v6 == other.v6
    override fun hashCode() = ip.hashCode() * 31 + bits + if (v6) 1 else 0

    companion object {
        /** «10.0.0.0/8», «2001:db8::/32» or a bare address (one host); null for anything else. */
        fun parse(text: String): Net? {
            val slash = text.indexOf('/')
            val addr = if (slash < 0) text else text.substring(0, slash)
            if (!org.maeneko.senawg.core.settings.isIpAddress(addr)) return null
            val bytes = try { InetAddress.getByName(addr).address } catch (_: Exception) { return null }
            val v6 = bytes.size == 16
            val max = bytes.size * 8
            val bits = if (slash < 0) max else text.substring(slash + 1).toIntOrNull() ?: return null
            if (bits !in 0..max) return null
            val value = BigInteger(1, bytes)
            // The host bits are cleared: «10.1.2.3/8» is the network 10.0.0.0/8.
            val mask = BigInteger.ONE.shiftLeft(max - bits).subtract(BigInteger.ONE)
            return Net(value.andNot(mask), bits, v6)
        }
    }
}

/** An IPv6 address as RFC 5952 writes it: lower case, the longest run of zero groups (two or more) as «::». */
private fun compressV6(groups: IntArray): String {
    var bestStart = -1
    var bestLen = 0
    var i = 0
    while (i < 8) {
        if (groups[i] != 0) { i++; continue }
        var j = i
        while (j < 8 && groups[j] == 0) j++
        if (j - i > bestLen) { bestStart = i; bestLen = j - i }
        i = j
    }
    if (bestLen < 2) return groups.joinToString(":") { it.toString(16) }
    val head = groups.take(bestStart).joinToString(":") { it.toString(16) }
    val tail = groups.drop(bestStart + bestLen).joinToString(":") { it.toString(16) }
    return "$head::$tail"
}

/** Everything of one family except [excluded], as the fewest networks that make it up. */
fun complement(excluded: List<Net>, v6: Boolean): List<Net> {
    val out = ArrayList<Net>()
    fun walk(p: Net, ex: List<Net>) {
        if (ex.any { it.covers(p) }) return
        val inside = ex.filter { p.covers(it) }
        if (inside.isEmpty()) {
            out += p
            return
        }
        val (low, high) = p.halves()
        walk(low, inside.filter { low.covers(it) })
        walk(high, inside.filter { high.covers(it) })
    }
    walk(Net(BigInteger.ZERO, 0, v6), excluded.filter { it.v6 == v6 })
    return out
}

/** The routes to give VpnService.Builder: [add] go in, [exclude] are left out (only where the system can exclude; else it is already done). */
data class BuilderRoutes(val add: List<Net>, val exclude: List<Net>)

/**
 * [nativeExclude]: Builder.excludeRoute exists (Android 13+). Before it, «everything but these» is spelled out as the networks
 * that make it up, which is a few dozen routes for each address left out.
 */
fun builderRoutes(spec: RouteSpec, nativeExclude: Boolean): BuilderRoutes {
    val include = spec.include.mapNotNull(Net::parse)
    if (!spec.full) return BuilderRoutes(include, emptyList())
    val exclude = spec.exclude.mapNotNull(Net::parse)
    if (nativeExclude) {
        val everything = listOf(Net(BigInteger.ZERO, 0, false), Net(BigInteger.ZERO, 0, true))
        return BuilderRoutes(everything + include, exclude)
    }
    return BuilderRoutes(complement(exclude, false) + complement(exclude, true) + include, emptyList())
}
