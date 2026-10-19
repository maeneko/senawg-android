package org.maeneko.senawg.core.config

enum class AwgVersion(val label: String) {
    WIREGUARD("WireGuard"),
    LEGACY("Legacy (1.5)"),
    V2("AmneziaWG 2.0"),

    /** 3.0 and 3.1 differ only in which daemon can run them; the user sees «3.1» for both, as in the Amnezia app. */
    V3("AmneziaWG 3.1"),
    V3_1("AmneziaWG 3.1"),
}

/** .conf key (lowercased, no underscores) → UAPI key, for everything beyond the 1.0 core (jc…h4). */
val AWG_EXTRA_KEYS: Map<String, String> = mapOf(
    "i1" to "i1", "i2" to "i2", "i3" to "i3", "i4" to "i4", "i5" to "i5",
    "s3" to "s3", "s4" to "s4",
    "headerprotectionkey" to "header_protection_key",
    "contentpaddingaddition" to "content_padding_addition",
    "rekeyaftertime" to "rekey_after_time",
    "rekeytimeout" to "rekey_timeout",
    "rejectaftertime" to "reject_after_time",
    "keepalivetimeout" to "keepalive_timeout",
    "maxhandshakeattempts" to "max_handshake_attempts",
    "randomtrailers" to "random_trailers",
    "disablecookies" to "disable_cookies",
)

/** 3.1 switches. Amnezia writes them as on/off; only an enabled one needs a 3.1 daemon. */
val AWG_TOGGLES = listOf("random_trailers", "disable_cookies")

private val ON = setOf("on", "1", "true", "t", "yes")

/** Same reading as the Amnezia client: anything else is off. */
fun awgToggleOn(value: String?): Boolean = (value ?: "").trim().lowercase() in ON

private val V30 = listOf(
    "header_protection_key", "content_padding_addition", "rekey_after_time", "rekey_timeout",
    "reject_after_time", "keepalive_timeout", "max_handshake_attempts",
)
private val V20 = listOf("s3", "s4")
private val V15 = listOf("i1", "i2", "i3", "i4", "i5")

/** Configs carry no version field: the generation is inferred from which parameters are present. */
fun detectAwgVersion(awg: AwgParams): AwgVersion {
    fun has(keys: List<String>) = keys.any { it in awg.extra }
    if (AWG_TOGGLES.any { awgToggleOn(awg.extra[it]) }) return AwgVersion.V3_1
    if (has(V30)) return AwgVersion.V3
    val headers = listOf(awg.h1, awg.h2, awg.h3, awg.h4)
    if (has(V20) || headers.any { '-' in it }) return AwgVersion.V2
    val defaultHeaders = headers.withIndex().all { (i, h) -> h == (i + 1).toString() }
    if (has(V15) || awg.jc > 0 || awg.s1 > 0 || awg.s2 > 0 || !defaultHeaders) return AwgVersion.LEGACY
    return AwgVersion.WIREGUARD
}
