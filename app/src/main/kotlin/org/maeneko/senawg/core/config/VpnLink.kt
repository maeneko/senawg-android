package org.maeneko.senawg.core.config

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private const val PREFIX = "vpn://"
private val PAYLOAD = Regex("^[A-Za-z0-9_\\-+/=]+$")

/** vpn://<base64url(qCompress(json))>, qCompress = 4-byte big-endian length + zlib stream. */
fun decodeVpnLink(link: String): JsonObject {
    val trimmed = link.trim()
    if (!trimmed.lowercase().startsWith(PREFIX)) throw VpnLinkError("Ссылка должна начинаться с vpn://")
    val payload = trimmed.substring(PREFIX.length).filter { !it.isWhitespace() }
    if (payload.isEmpty()) throw VpnLinkError("В ссылке нет данных после vpn://")
    if (!PAYLOAD.matches(payload)) throw VpnLinkError("Ссылка повреждена: недопустимые символы")

    val raw = lenientBase64(payload)
    val json = inflateQ(raw) ?: raw.toString(Charsets.UTF_8) // some exports are plain base64 JSON, uncompressed

    return try {
        Json.parseToJsonElement(json) as? JsonObject ?: throw IllegalArgumentException()
    } catch (_: Exception) {
        throw VpnLinkError("Не удалось прочитать ссылку: содержимое не похоже на конфиг Amnezia")
    }
}

/** The JSON inside a qCompress blob, or null when it is not one (too short, not zlib, length does not match). */
private fun inflateQ(raw: ByteArray): String? {
    if (raw.size < 5) return null
    val expected = raw.copyOfRange(0, 4).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
    val inflater = Inflater()
    return try {
        inflater.setInput(raw, 4, raw.size - 4)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) return null
            out.write(buf, 0, n)
        }
        if (out.size().toLong() != expected) null else out.toByteArray().toString(Charsets.UTF_8) // ByteArrayOutputStream.toString(Charset) is API 33
    } catch (_: DataFormatException) {
        null
    } finally {
        inflater.end()
    }
}

fun encodeVpnLink(config: JsonObject): String {
    val json = config.toString().toByteArray(Charsets.UTF_8)
    val deflater = Deflater()
    deflater.setInput(json)
    deflater.finish()
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
    deflater.end()
    val header = ByteArray(4) { i -> (json.size ushr (24 - 8 * i)).toByte() }
    return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(header + out.toByteArray())
}
