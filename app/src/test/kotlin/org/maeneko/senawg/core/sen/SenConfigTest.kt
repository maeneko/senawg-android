package org.maeneko.senawg.core.sen

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The plan's fields of GET /sub/v1/config: optional, and never allowed to break a key that otherwise works. */
class SenConfigTest {
    private fun config(vararg extra: Pair<String, JsonElement>) = buildJsonObject {
        put("rev", "r1")
        put("servers", buildJsonArray {
            add(buildJsonObject {
                put("id", 0)
                put("endpoint", "203.0.113.7:47619")
                put("server_pub", "pub")
                put("address", "10.9.0.1/32")
            })
        })
        for ((k, v) in extra) put(k, v)
    }

    private fun plan(vararg fields: Pair<String, JsonElement>) = parseSenConfig(config(*fields)).limits

    @Test
    fun allFourFieldsAreRead() {
        val limits = plan(
            "expires_at" to JsonPrimitive(1_800_000_000),
            "limit_bytes" to JsonPrimitive(100_000_000_000L),
            "used_bytes" to JsonPrimitive(1_234L),
            "blocked" to JsonPrimitive("traffic"),
        )
        // seconds on the wire, ms here.
        assertEquals(SenLimits(1_800_000_000_000L, 100_000_000_000L, 1_234L, BlockReason.TRAFFIC), limits)
    }

    @Test
    fun zeroExpiryMeansNoDate() {
        assertEquals(
            SenLimits(null, 10L, null, null),
            plan("expires_at" to JsonPrimitive(0), "limit_bytes" to JsonPrimitive(10)),
        )
        // A zero alone is not a plan: a plain key's config stays what it was.
        assertNull(plan("expires_at" to JsonPrimitive(0)))
    }

    @Test
    fun absentFieldsStayNull() {
        assertEquals(SenLimits(1_800_000_000_000L, null, null, null), plan("expires_at" to JsonPrimitive(1_800_000_000)))
        assertEquals(SenLimits(null, 50L, null, null), plan("limit_bytes" to JsonPrimitive(50)))
        // No plan fields at all: no limits, and the config still parsed.
        assertNull(plan())
        assertEquals("r1", parseSenConfig(config()).rev)
    }

    @Test
    fun everyBlockReasonIsKnown() {
        val expected = mapOf(
            "expired" to BlockReason.EXPIRED,
            "traffic" to BlockReason.TRAFFIC,
            "manual" to BlockReason.MANUAL,
            "api" to BlockReason.API,
        )
        for ((wire, reason) in expected) {
            assertEquals(wire, reason, plan("blocked" to JsonPrimitive(wire))?.blocked)
        }
        assertNull(plan("blocked" to JsonPrimitive("surprise")))
    }

    @Test
    fun wrongTypesAndNegativesAreDroppedWithoutBreakingTheConfig() {
        val cfg = parseSenConfig(
            config(
                "expires_at" to JsonPrimitive("1800000000"),
                "limit_bytes" to JsonPrimitive("100"),
                "used_bytes" to JsonPrimitive(-5),
            ),
        )
        assertNull(cfg.limits)
        assertEquals(1, cfg.servers.size)
        assertEquals("203.0.113.7:47619", cfg.servers.single().endpoint)

        // One bad field does not take the good ones with it.
        val mixed = plan(
            "expires_at" to JsonPrimitive("soon"),
            "limit_bytes" to JsonPrimitive(-1),
            "used_bytes" to JsonPrimitive(42),
            "blocked" to JsonPrimitive("expired"),
        )
        assertEquals(SenLimits(null, null, 42L, BlockReason.EXPIRED), mixed)
    }
}
