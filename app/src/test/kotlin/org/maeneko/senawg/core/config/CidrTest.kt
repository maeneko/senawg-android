package org.maeneko.senawg.core.config

import org.maeneko.senawg.core.tunnel.Outcome
import org.maeneko.senawg.core.tunnel.ProbeResult
import org.maeneko.senawg.core.tunnel.describeProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CidrTest {
    @Test
    fun coverage() {
        val full = listOf("0.0.0.0/0", "::/0")
        assertTrue(allowedCovers(full, "1.1.1.1"))
        assertTrue(allowedCovers(full, "2606:4700::1111"))
        assertTrue(allowedCovers(listOf("10.8.1.0/24"), "10.8.1.1"))
        assertFalse(allowedCovers(listOf("10.8.1.0/24"), "1.1.1.1"))
        assertFalse(allowedCovers(listOf("10.8.1.0/24"), "10.8.2.1"))
        assertTrue(allowedCovers(listOf("1.1.1.1"), "1.1.1.1")) // a bare address is one host
        assertFalse(allowedCovers(listOf("1.1.1.1"), "1.1.1.2"))
        assertFalse(allowedCovers(listOf("0.0.0.0/0"), "2606:4700::1111")) // families do not mix
        assertFalse(allowedCovers(listOf("example.com", "10.0.0.0/99", "10.0.0.0/x"), "10.0.0.1")) // junk covers nothing
        assertTrue(allowedCovers(listOf("1.0.0.0/8"), "1.255.255.255"))
    }

    @Test
    fun aProbeThatBypassesTheTunnelIsNotCalledOneThatGoesThroughIt() {
        val split = ProbeResult(Outcome.OK, tcpMs = 30, dnsOk = true, udpDns = Outcome.OK, udpDnsServer = "10.8.1.1", viaTunnel = false)
        val line = describeProbe(split).first().message
        assertTrue(line, line.contains("мимо туннеля") && line.contains("AllowedIPs"))
        assertFalse(line.contains("через туннель"))
        assertTrue(split.carries) // the tunnel's own DNS answered

        assertFalse(split.copy(udpDns = Outcome.TIMEOUT).carries) // … and when it does not, nothing passes
        assertTrue(ProbeResult(Outcome.TIMEOUT, dnsOk = false, viaTunnel = false, dnsViaTunnel = false).carries) // nothing was asked of the tunnel
        assertFalse(ProbeResult(Outcome.TIMEOUT, dnsOk = false).carries)
        assertEquals(true, ProbeResult(Outcome.OK, dnsOk = true).carries)
    }

    private fun ProbeResult.copy(udpDns: Outcome? = this.udpDns) =
        ProbeResult(tcp, tcpMs, dnsOk, dnsAfterSec, udpDns, udpDnsServer, rxDelta, txDelta, viaTunnel, dnsViaTunnel)
}
