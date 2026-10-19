package org.maeneko.senawg.core.qr

import java.util.Base64
import org.maeneko.senawg.core.config.lenientBase64

/** What one scanned code added to the key being collected. */
sealed interface QrProgress {
    /** The key is whole: paste this into the key field. */
    data class Done(val text: String) : QrProgress

    /** One piece of a key split over several codes: [have] of [total] seen so far. */
    data class Partial(val have: Int, val total: Int) : QrProgress

    /** Not a key (some other QR), or a piece of a different series than the one being collected. */
    data object Ignored : QrProgress
}

private const val MAGIC = 1984 // Amnezia's qrMagicCode, first two bytes of every piece
private val INTERFACE_SECTION = Regex("(?im)^\\s*\\[Interface]")

/**
 * Turns scanned codes into a key. A `vpn://` or `sen://` link or the text of a .conf is one code and done at once. Amnezia's
 * own export of a long key is a series of codes, each base64url of: magic (2 bytes, 1984), pieces in the series (1),
 * this piece's number (1), then the data's length (4, big endian) and a slice of it; the slices put together are what
 * follows `vpn://` in the link. The pieces may be scanned in any order, and a piece seen twice is fine.
 */
class QrKeyAssembler {
    private var total = 0
    private val pieces = HashMap<Int, ByteArray>()

    fun reset() {
        total = 0
        pieces.clear()
    }

    fun add(scanned: String): QrProgress {
        val text = scanned.trim()
        if (isWhole(text)) return QrProgress.Done(text)
        val piece = parsePiece(text) ?: return QrProgress.Ignored
        val (count, index, data) = piece
        if (total != 0 && count != total) return QrProgress.Ignored // another series: not mixed in
        total = count
        pieces[index] = data
        if (pieces.size < total) return QrProgress.Partial(pieces.size, total)
        val bytes = (0 until total).fold(ByteArray(0)) { acc, i -> acc + pieces.getValue(i) }
        reset()
        val asText = String(bytes, Charsets.UTF_8)
        return QrProgress.Done(if (asText.startsWith("vpn://") || asText.startsWith("sen://")) asText else "vpn://" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))
    }

    private fun isWhole(text: String) =
        text.startsWith("vpn://", ignoreCase = true) || text.startsWith("sen://", ignoreCase = true) || INTERFACE_SECTION.containsMatchIn(text)

    private fun parsePiece(text: String): Triple<Int, Int, ByteArray>? {
        if (text.length < 8 || !text.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '=' }) return null
        val b = try {
            lenientBase64(text)
        } catch (_: Exception) {
            return null
        }
        if (b.size < 8 || (b[0].toInt() and 0xff shl 8 or (b[1].toInt() and 0xff)) != MAGIC) return null
        val count = b[2].toInt() and 0xff
        val index = b[3].toInt() and 0xff
        val len = ((b[4].toLong() and 0xff) shl 24) or ((b[5].toLong() and 0xff) shl 16) or ((b[6].toLong() and 0xff) shl 8) or (b[7].toLong() and 0xff)
        if (count < 1 || index >= count || len != (b.size - 8).toLong()) return null
        return Triple(count, index, b.copyOfRange(8, b.size))
    }
}
