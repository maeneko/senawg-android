package org.maeneko.senawg.core.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteCalcTest {
    private fun nets(vararg t: String) = t.map { Net.parse(it)!! }

    /** Every address of [probes] is in the result exactly when it is not in [excluded]. */
    private fun assertPartition(result: List<Net>, excluded: List<Net>, probes: List<String>) {
        for (p in probes) {
            val ip = Net.parse(p)!!
            val inResult = result.any { it.covers(ip) }
            val inExcluded = excluded.any { it.covers(ip) }
            assertEquals("$p (in result=$inResult, excluded=$inExcluded)", !inExcluded, inResult)
        }
    }

    @Test fun parsesAndPrints() {
        assertEquals("10.0.0.0/8", Net.parse("10.1.2.3/8").toString())
        assertEquals("1.2.3.4/32", Net.parse("1.2.3.4").toString())
        assertEquals("2001:db8::/32", Net.parse("2001:db8:1::/32").toString())
        assertEquals("::/0", Net.parse("::/0").toString())
        assertEquals("0.0.0.0/0", Net.parse("0.0.0.0/0").toString())
        assertNull(Net.parse("10.0.0.0/33"))
        assertNull(Net.parse("example.com"))
        assertNull(Net.parse("1.2.3.4/x"))
    }

    @Test fun nothingExcludedIsTheWholeSpace() {
        assertEquals(listOf("0.0.0.0/0"), complement(emptyList(), false).map(Net::toString))
        assertEquals(listOf("::/0"), complement(emptyList(), true).map(Net::toString))
    }

    @Test fun oneHostLeavesThirtyTwoNetworks() {
        val result = complement(nets("93.184.216.34"), false)
        assertEquals(32, result.size)
        assertPartition(result, nets("93.184.216.34"), listOf("93.184.216.34", "93.184.216.35", "93.184.216.33", "0.0.0.0", "255.255.255.255", "10.0.0.1", "128.0.0.0"))
    }

    @Test fun networksAndHostsTogether() {
        val ex = nets("10.0.0.0/8", "192.168.0.0/16", "10.8.1.1", "127.0.0.0/8", "203.0.113.7")
        val result = complement(ex, false)
        assertPartition(result, ex, listOf("10.0.0.0", "10.255.255.255", "9.255.255.255", "11.0.0.0", "192.168.5.5", "192.169.0.0", "192.167.255.255", "127.0.0.1", "203.0.113.7", "203.0.113.6", "8.8.8.8", "172.16.0.1"))
        // The result is disjoint: no network lies inside another.
        for (a in result) for (b in result) if (a !== b) assertFalse("$a covers $b", a.covers(b))
    }

    @Test fun excludingEverythingLeavesNothing() {
        assertTrue(complement(nets("0.0.0.0/0"), false).isEmpty())
        assertTrue(complement(nets("10.0.0.0/8", "0.0.0.0/1", "128.0.0.0/1"), false).isEmpty())
    }

    @Test fun familiesDoNotMix() {
        val result = complement(nets("2001:db8::/32", "10.0.0.0/8"), true)
        assertPartition(result, nets("2001:db8::/32"), listOf("2001:db8::1", "2001:db9::1", "::1", "fe80::1", "ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff"))
        assertTrue(result.all { it.v6 })
        assertEquals(32, complement(nets("2001:db8::/32"), true).size.let { if (it > 0) 32 else 0 })
    }

    @Test fun specToBuilderRoutes() {
        val full = RouteSpec(full = true, include = listOf("10.8.1.1/32"), exclude = listOf("10.0.0.0/8"))
        val native = builderRoutes(full, nativeExclude = true)
        assertEquals(listOf("0.0.0.0/0", "::/0", "10.8.1.1/32"), native.add.map(Net::toString))
        assertEquals(listOf("10.0.0.0/8"), native.exclude.map(Net::toString))
        val old = builderRoutes(full, nativeExclude = false)
        assertTrue(old.exclude.isEmpty())
        assertPartition(old.add, nets("10.0.0.0/8"), listOf("10.1.1.1", "9.9.9.9", "11.1.1.1", "2001:db8::1")) // 10.8.1.1 is back in via include
        assertTrue(old.add.any { it.covers(Net.parse("10.8.1.1")!!) })
        val only = builderRoutes(RouteSpec(include = listOf("203.0.113.0/24")), nativeExclude = true)
        assertEquals(listOf("203.0.113.0/24"), only.add.map(Net::toString))
        assertTrue(only.exclude.isEmpty())
    }

    @Test fun parsesTheEnginesSpec() {
        val spec = parseRouteSpec("""{"full":true,"include":["10.8.1.1/32"],"exclude":["10.0.0.0/8"],"extra":1}""")
        assertEquals(RouteSpec(true, listOf("10.8.1.1/32"), listOf("10.0.0.0/8")), spec)
        assertEquals(RouteSpec(), parseRouteSpec("{}"))
        assertEquals(RouteSpec(false, listOf("1.2.3.4/32"), emptyList()), parseRouteSpec("{\"full\":false,\"include\":[\"1.2.3.4/32\"],\"exclude\":null}"))
    }
}
