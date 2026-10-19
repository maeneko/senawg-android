package org.maeneko.senawg.vpn

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maeneko.senawg.core.config.TunnelStats
import org.maeneko.senawg.core.config.allowedCovers
import org.maeneko.senawg.core.config.best
import org.maeneko.senawg.core.config.buildDnsQueryFor
import org.maeneko.senawg.core.config.isReplyTo
import org.maeneko.senawg.core.config.pingTargets
import org.maeneko.senawg.core.tunnel.Outcome
import org.maeneko.senawg.core.tunnel.PROBE_HOST
import org.maeneko.senawg.core.tunnel.PROBE_IP
import org.maeneko.senawg.core.tunnel.PROBE_PORT
import org.maeneko.senawg.core.tunnel.ProbeResult

/** True for a response to [id] with RCODE 0 and at least one answer. */
internal fun isDnsAnswer(msg: ByteArray, length: Int, id: Int): Boolean =
    isReplyTo(msg, length, id) && (msg[3].toInt() and 0x0f) == 0 && (((msg[6].toInt() and 0xff) shl 8) or (msg[7].toInt() and 0xff)) > 0

private fun randomLabel() = Random.nextLong().toULong().toString(36).take(8)

/** One query, one answer, one number: milliseconds, or null when nothing came back in time. */
private fun dnsRoundTrip(server: String, fqdn: String, timeoutMs: Int, requireAnswer: Boolean): Pair<Boolean, Long> {
    val id = Random.nextInt(0x10000)
    val query = buildDnsQueryFor(id, fqdn)
    DatagramSocket().use { socket ->
        socket.soTimeout = timeoutMs
        val addr = InetAddress.getByName(server)
        val started = System.nanoTime()
        socket.send(DatagramPacket(query, query.size, addr, 53))
        val buf = ByteArray(1500)
        val deadline = started + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadline) {
            val p = DatagramPacket(buf, buf.size)
            socket.receive(p)
            val ok = if (requireAnswer) isDnsAnswer(buf, p.length, id) else isReplyTo(buf, p.length, id)
            if (ok) return true to (System.nanoTime() - started) / 1_000_000
        }
    }
    return false to 0
}

/**
 * Round-trip time measured with a DNS query, because WireGuard has no latency of its own to report. A DNS server
 * always answers, which ICMP hosts often do not; with the tunnel up the query goes through it. Three probes go out at
 * once and the best is kept.
 */
suspend fun measurePing(dns: List<String>): Int? = withContext(Dispatchers.IO) {
    val target = pingTargets(dns).first()
    val samples = coroutineScope {
        List(3) {
            async {
                try {
                    val (ok, ms) = dnsRoundTrip(target, "${randomLabel()}.example.com", 2000, requireAnswer = false)
                    if (ok) ms.toDouble() else null
                } catch (_: Exception) {
                    null
                }
            }
        }.map { it.await() }
    }
    best(samples)
}

private fun tcpProbe(): Pair<Outcome, Long> {
    val started = System.nanoTime()
    return try {
        Socket().use { it.connect(InetSocketAddress(PROBE_IP, PROBE_PORT), 5000) }
        Outcome.OK to (System.nanoTime() - started) / 1_000_000
    } catch (_: java.net.SocketTimeoutException) {
        Outcome.TIMEOUT to (System.nanoTime() - started) / 1_000_000
    } catch (_: Exception) {
        Outcome.ERROR to (System.nanoTime() - started) / 1_000_000
    }
}

private fun udpDnsProbe(server: String): Outcome = try {
    // A real name: an answer to it proves the server resolves, not just that it is there.
    if (dnsRoundTrip(server, PROBE_HOST, 4000, requireAnswer = true).first) Outcome.OK else Outcome.TIMEOUT
} catch (_: java.net.SocketTimeoutException) {
    Outcome.TIMEOUT
} catch (_: Exception) {
    Outcome.ERROR
}

/** The system resolver, retried for ~10 s: right after the tunnel comes up it may need a moment. */
private suspend fun dnsProbe(): Pair<Boolean, Int?> {
    val started = System.currentTimeMillis()
    while (System.currentTimeMillis() - started < 10_000) {
        val ok = withTimeoutOrNull(3000) { withContext(Dispatchers.IO) { runCatching { InetAddress.getByName(PROBE_HOST) }.isSuccess } }
        if (ok == true) return true to ((System.currentTimeMillis() - started) / 1000).toInt()
        delay(1000)
    }
    return false to null
}

/**
 * Unprivileged end-to-end check of a freshly handshaken tunnel. [allowedIps] are the server's allowed addresses: they
 * decide which of the probes really travel through the tunnel. [dnsServer] is the tunnel's DNS, null when it has none.
 */
suspend fun probeTunnel(stats: suspend () -> TunnelStats, allowedIps: List<String>, dnsServer: String?): ProbeResult = withContext(Dispatchers.IO) {
    val before = stats()
    val server = dnsServer ?: PROBE_IP
    val (tcp, udp) = coroutineScope {
        val t = async { tcpProbe() }
        val u = async { udpDnsProbe(server) }
        t.await() to u.await()
    }
    val (dnsOk, after) = dnsProbe()
    val now = stats()
    ProbeResult(
        tcp = tcp.first, tcpMs = tcp.second, dnsOk = dnsOk, dnsAfterSec = after,
        udpDns = udp, udpDnsServer = server,
        rxDelta = now.rxBytes - before.rxBytes, txDelta = now.txBytes - before.txBytes,
        viaTunnel = allowedCovers(allowedIps, PROBE_IP), dnsViaTunnel = allowedCovers(allowedIps, server),
    )
}
