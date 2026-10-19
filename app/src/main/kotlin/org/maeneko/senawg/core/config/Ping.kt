package org.maeneko.senawg.core.config

import kotlin.math.floor

/** Resolvers to fall back on when the configuration names none. They answer from anywhere. */
val PUBLIC_DNS = listOf("1.1.1.1", "8.8.8.8")

private val IPV4 = Regex("^(?:(?:0|[1-9]\\d{0,2})\\.){3}(?:0|[1-9]\\d{0,2})$")

fun isIpv4(s: String): Boolean = IPV4.matches(s) && s.split('.').all { it.toInt() <= 255 }

private fun label(text: String): List<Int> = listOf(text.length) + text.map { it.code }

/** A standard recursive A/IN query for [fqdn]. */
fun buildDnsQueryFor(id: Int, fqdn: String): ByteArray =
    (listOf(id shr 8, id and 0xff, 0x01, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0) +
        fqdn.split('.').flatMap(::label) + listOf(0x00, 0x00, 0x01, 0x00, 0x01))
        .map { it.toByte() }.toByteArray()

/** A query for <name>.example.com — the smallest thing a resolver will answer; a random [name] keeps every probe distinct. */
fun buildDnsQuery(id: Int, name: String): ByteArray = buildDnsQueryFor(id, "$name.example.com")

/** Ours only if it is a response and carries the id we sent. */
fun isReplyTo(message: ByteArray, length: Int, id: Int): Boolean =
    length >= 12 && ((message[0].toInt() and 0xff) shl 8 or (message[1].toInt() and 0xff)) == id && (message[2].toInt() and 0x80) != 0

/** The best of what came back, rounded; jitter only ever adds delay, so the smallest sample is the honest one. */
fun best(samples: List<Double?>): Int? = samples.filterNotNull().minOrNull()?.let { floor(it + 0.5).toInt() }

/** Which server to ask: the one the tunnel pushed, or a public resolver when it pushed none. */
fun pingTargets(dns: List<String>): List<String> = dns.filter(::isIpv4).ifEmpty { PUBLIC_DNS }
