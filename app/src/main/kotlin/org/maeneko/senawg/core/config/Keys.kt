package org.maeneko.senawg.core.config

import java.util.Base64
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode

/**
 * Reads base64 the way Node's Buffer does: either alphabet, padding optional, anything else skipped.
 * Configs come from other people's tools, so the same leniency as the desktop keeps them importable.
 */
fun lenientBase64(text: String): ByteArray {
    val clean = text.map { if (it == '-') '+' else if (it == '_') '/' else it }
        .filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' }
        .joinToString("")
    // A lone trailing character carries no whole byte; Node drops it, Java refuses it.
    return Base64.getMimeDecoder().decode(if (clean.length % 4 == 1) clean.dropLast(1) else clean)
}

/** WireGuard keys are 32 bytes: base64 in .conf / Amnezia JSON, lowercase hex in UAPI. */
fun base64ToHex(key: String): String {
    val bytes = lenientBase64(key.trim())
    if (bytes.size != 32) throw AppError(ErrorCode.CFG_03, mapOf("key" to "Ключ"), "ожидается 32 байта в base64")
    return bytes.toHex()
}

fun hexToBase64(hex: String): String {
    if (hex.length != 64 || !hex.all { it in "0123456789abcdefABCDEF" }) throw AppError(ErrorCode.CFG_03, mapOf("key" to "Ключ"), "ожидается 32 байта в hex")
    return Base64.getEncoder().encodeToString(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
