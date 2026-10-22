package org.maeneko.senawg.core.sen

import java.security.MessageDigest
import java.util.zip.CRC32
import org.maeneko.senawg.core.config.lenientBase64
import org.maeneko.senawg.core.config.toHex
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode

/**
 * sen:// — subscription link (master key) and the signatures of the /sub/v1 protocol. Byte layout and signing
 * scheme: forgetting/docs/sen-link.md; this is a port of the desktop's config/senLink.ts, message for message.
 */
const val SEN_PREFIX = "sen://"

private val LOGIN = Regex("^[A-Za-z0-9_.-]{1,64}$")
private val PAYLOAD = Regex("^[A-Za-z0-9_-]+$")
private val DOMAIN = Regex("^[A-Za-z0-9.-]+$")
private const val SEN_VERSION = 1
private const val FLAG_TLS = 0x01
private const val ADDR_V4 = 0x04
private const val ADDR_V6 = 0x06
private const val ADDR_DOMAIN = 0x44

class SenLinkError(code: ErrorCode, params: Map<String, String> = emptyMap(), detail: String? = null) : AppError(code, params, detail)

data class SenAddr(val host: String, val port: Int)

class SenLink(
    val tls: Boolean,
    val addrs: List<SenAddr>,
    /** 16 bytes; only needed to register a device. */
    val secret: ByteArray,
    /** 32 bytes, Ed25519: signs every response of the server. */
    val signPub: ByteArray,
    /** 32 bytes, SHA-256 of the server certificate's SPKI; only with tls. */
    val tlsPin: ByteArray?,
    val name: String,
    /** The MA7 account after «#»; null for a link without one. */
    val login: String?,
)

fun isSenLink(text: String): Boolean = text.trim().lowercase().startsWith(SEN_PREFIX)

private fun bytesToIpv6(b: ByteArray): String {
    val g = (0 until 8).map { (((b[it * 2].toInt() and 0xff) shl 8) or (b[it * 2 + 1].toInt() and 0xff)).toString(16) }
    // The longest run of zeros folds into «::», as in the usual text form.
    var bestStart = -1
    var bestLen = 0
    var i = 0
    while (i < 8) {
        if (g[i] != "0") {
            i++
            continue
        }
        var j = i
        while (j < 8 && g[j] == "0") j++
        if (j - i > bestLen) {
            bestStart = i
            bestLen = j - i
        }
        i = j
    }
    if (bestLen < 2) return g.joinToString(":")
    return g.subList(0, bestStart).joinToString(":") + "::" + g.subList(bestStart + bestLen, 8).joinToString(":")
}

fun decodeSenLink(link: String): SenLink {
    val t = link.trim()
    if (!isSenLink(t)) throw SenLinkError(ErrorCode.LNK_02)
    val hash = t.indexOf('#')
    // «sen://…#» with nothing after it is a link without an account, not a broken one.
    val login = if (hash == -1) "" else t.substring(hash + 1).trim()
    if (login.isNotEmpty() && !LOGIN.matches(login)) throw SenLinkError(ErrorCode.LNK_06)
    val payload = t.substring(SEN_PREFIX.length, if (hash == -1) t.length else hash).filterNot { it.isWhitespace() }
    if (!PAYLOAD.matches(payload)) throw SenLinkError(ErrorCode.LNK_04, mapOf("kind" to "sen://"), "недопустимые символы")
    val raw = lenientBase64(payload)
    if (raw.size < 3 + 4) throw SenLinkError(ErrorCode.LNK_07, detail = "слишком короткая")

    val body = raw.copyOfRange(0, raw.size - 4)
    val crc = ((raw[raw.size - 4].toLong() and 0xff) shl 24) or ((raw[raw.size - 3].toLong() and 0xff) shl 16) or
        ((raw[raw.size - 2].toLong() and 0xff) shl 8) or (raw[raw.size - 1].toLong() and 0xff)
    if (crc != CRC32().apply { update(body) }.value) throw SenLinkError(ErrorCode.LNK_08)

    var off = 0
    fun take(n: Int): ByteArray {
        if (off + n > body.size) throw SenLinkError(ErrorCode.LNK_07, detail = "обрезана")
        return body.copyOfRange(off, off + n).also { off += n }
    }
    fun u8() = take(1)[0].toInt() and 0xff

    val version = u8()
    if (version != SEN_VERSION) throw SenLinkError(ErrorCode.LNK_09, detail = "версия $version")
    val flags = u8()
    if (flags and FLAG_TLS.inv() != 0) throw SenLinkError(ErrorCode.LNK_09, detail = "флаги $flags")
    val n = u8()
    if (n < 1 || n > 3) throw SenLinkError(ErrorCode.LNK_10, detail = "адресов: $n")

    val addrs = ArrayList<SenAddr>()
    repeat(n) {
        val host = when (val type = u8()) {
            ADDR_V4 -> take(4).joinToString(".") { (it.toInt() and 0xff).toString() }
            ADDR_V6 -> bytesToIpv6(take(16))
            ADDR_DOMAIN -> {
                val len = u8()
                if (len < 1) throw SenLinkError(ErrorCode.LNK_10, detail = "пустой домен")
                String(take(len), Charsets.UTF_8).also { if (!DOMAIN.matches(it)) throw SenLinkError(ErrorCode.LNK_10, detail = "неверный домен") }
            }
            else -> throw SenLinkError(ErrorCode.LNK_10, detail = "тип адреса $type")
        }
        val p = take(2)
        val port = ((p[0].toInt() and 0xff) shl 8) or (p[1].toInt() and 0xff)
        if (port == 0) throw SenLinkError(ErrorCode.LNK_10, detail = "порт 0")
        addrs += SenAddr(host, port)
    }

    val secret = take(16)
    val signPub = take(32)
    val tls = flags and FLAG_TLS != 0
    val tlsPin = if (tls) take(32) else null
    val nameLen = u8()
    if (nameLen > 64) throw SenLinkError(ErrorCode.LNK_11, detail = "имя длиннее 64 байт")
    val name = String(take(nameLen), Charsets.UTF_8)
    if (off != body.size) throw SenLinkError(ErrorCode.LNK_11, detail = "лишние данные в конце")

    return SenLink(tls, addrs, secret, signPub, tlsPin, name, login.ifEmpty { null })
}

/** «host:port» for a URL/log; IPv6 goes in brackets. */
fun addrString(a: SenAddr): String = if (a.host.contains(':')) "[${a.host}]:${a.port}" else "${a.host}:${a.port}"

/** «host:port» or «[v6]:port» as the config's `endpoints` write it; null when it is not one. */
fun parseHostPort(text: String): SenAddr? {
    val i = text.lastIndexOf(':')
    if (i <= 0) return null
    val port = text.substring(i + 1).toIntOrNull() ?: return null
    val host = text.substring(0, i).removePrefix("[").removeSuffix("]")
    return if (host.isNotEmpty() && port in 1..65535) SenAddr(host, port) else null
}

fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

/** METHOD \n /path \n ts \n hex(sha256(body)); the path has no query, an empty body hashes as the empty string. */
fun requestSigString(method: String, path: String, ts: Long, body: ByteArray): String =
    "${method.uppercase()}\n$path\n$ts\n${sha256(body).toHex()}"

/** A response is {"body": "<JSON string>", "sig": "<base64url>"}; sig is Ed25519 over the UTF-8 bytes of body. */
fun verifyResponse(crypto: SenCrypto, body: Any?, sig: Any?, signPub: ByteArray): Boolean {
    if (body !is String || sig !is String || signPub.size != 32) return false
    return try {
        crypto.ed25519Verify(signPub, body.toByteArray(Charsets.UTF_8), lenientBase64(sig))
    } catch (_: Exception) {
        false
    }
}
