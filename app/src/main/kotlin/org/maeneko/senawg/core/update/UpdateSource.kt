package org.maeneko.senawg.core.update

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.maeneko.senawg.core.config.toHex
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.codedMessage
import org.maeneko.senawg.core.sen.SenCrypto

const val UPDATE_ORIGIN = "https://amnesia.ma7neko.ru"

/** The site's `os` for this application. */
const val UPDATE_OS = "android"

/**
 * Who may publish an update: Ed25519 public keys, raw 32 bytes in base64 — the desktop's own (src/main/update/signature.ts),
 * so one CI secret signs every system. The server that hands the file out can serve any file but cannot sign one.
 */
val UPDATE_KEYS: List<String> = listOf("q7qNUi4SWU95GF52Vw3n2bJAMlCXQToLD0aP37fGcQs=")

/** What is signed for one installer: scripts/sign-update.mjs writes the same lines. The name carries the version and the system. */
fun updateMessage(os: String, name: String, size: Long, sha256: String): String =
    listOf("senawg-update-v1", os, name, size.toString(), sha256).joinToString("\n")

/** Whether [sig] (base64 of 64 bytes) signs [message] with one of [keys]. */
fun verifyUpdate(crypto: SenCrypto, message: String, sig: String, keys: List<String> = UPDATE_KEYS): Boolean {
    val signature = try {
        Base64.getDecoder().decode(sig.trim())
    } catch (_: IllegalArgumentException) {
        return false
    }
    if (signature.size != 64) return false
    val bytes = message.toByteArray(Charsets.UTF_8)
    return keys.any { k ->
        try {
            crypto.ed25519Verify(Base64.getDecoder().decode(k), bytes, signature)
        } catch (_: Exception) {
            false
        }
    }
}

/** «1.2.3» against «1.2.10»; a pre-release (1.2.3-beta) is older than its release. */
fun isNewer(candidate: String, current: String): Boolean {
    fun parse(v: String): Pair<List<Int>, String> {
        val s = v.trim().removePrefix("v").removePrefix("V")
        val core = s.substringBefore('-')
        val pre = if ('-' in s) s.substringAfter('-') else ""
        return core.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 } to pre
    }
    val (a, aPre) = parse(candidate)
    val (b, bPre) = parse(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    if (aPre == bPre) return false
    if (aPre.isEmpty()) return true
    if (bPre.isEmpty()) return false
    return comparePre(aPre, bPre) > 0
}

/** «beta.2» before «beta.10»: the numbers count as numbers. */
private fun comparePre(a: String, b: String): Int {
    val x = a.split('.', '-')
    val y = b.split('.', '-')
    for (i in 0 until maxOf(x.size, y.size)) {
        val p = x.getOrNull(i) ?: return -1
        val q = y.getOrNull(i) ?: return 1
        val pn = p.toIntOrNull()
        val qn = q.toIntOrNull()
        val c = if (pn != null && qn != null) pn.compareTo(qn) else p.compareTo(q)
        if (c != 0) return c
    }
    return 0
}

/** A newer version the server offers. */
data class Found(val version: String, /** Bytes to download. */ val total: Long)

/** The server answered with a status of its own (an error page, a missing file). */
class UpdateHttpException(val status: Int, message: String) : IOException(message)

/** Where the bytes come from; the app's own is HttpURLConnection, the tests' a fake. Every call fails with an [IOException] or an [UpdateHttpException]. */
interface UpdateTransport {
    /** A small answer, read whole; no more than [max] bytes. */
    suspend fun get(url: String, max: Int): ByteArray

    /** The file's size by its `Content-Length`; 0 when the server does not say. */
    suspend fun size(url: String): Long

    /**
     * The file from byte [from] on. [begin] says how the server answered — status, where the body starts, how long it is — before
     * the first byte, and may throw to stop; [sink] gets every piece.
     */
    suspend fun download(url: String, from: Long, begin: (status: Int, start: Long, length: Long) -> Unit, sink: (ByteArray, Int) -> Unit)
}

/** An update that cannot be had: said to the person in the catalog's words, [detail] to the journal. */
class UpdateException(code: ErrorCode, params: Map<String, String> = emptyMap(), detail: String? = null) : AppError(code, params, detail)

/** The installer a check found; download hands back only version and size. */
private class Offer(val version: String, val url: String, val name: String)

private val MAX_SIG = 1024
private val APK_NAME = Regex("^SenAWG-([\\w.-]+)-android\\.apk$", RegexOption.IGNORE_CASE)
private val JSON = Json { ignoreUnknownKeys = true }

/**
 * The site's downloads API (`GET /api/page/downloads/android`) and the installer next to it. Only our own file name, on our own
 * site, is ever downloaded; nothing is handed to the installer until our key has signed exactly those bytes.
 */
class UpdateSource(
    private val transport: UpdateTransport,
    private val crypto: SenCrypto,
    private val current: String,
    private val dir: File,
    /** Where the site is; the debug build points it at a made-up one. */
    var origin: String = UPDATE_ORIGIN,
    /** Who may sign; the debug build adds its own. */
    var keys: List<String> = UPDATE_KEYS,
    private val log: (String) -> Unit = {},
    private val tries: Int = 3,
    private val pause: suspend (attempt: Int) -> Unit = { delay(1000L * it) },
) {
    private var offered: Offer? = null

    /**
     * The newer version, or null when there is none — and when the site does not offer this system at all yet (it answers 400 for
     * an `os` it does not know, 404 while no APK is uploaded), which is no reason to tell the person anything.
     */
    suspend fun check(): Found? {
        val body = try {
            retry("проверка версии") { transport.get("$origin/api/page/downloads/$UPDATE_OS", 64 * 1024) }
        } catch (e: UpdateHttpException) {
            if (e.status == 400 || e.status == 404) return null
            throw UpdateException(ErrorCode.UPD_02, detail = "HTTP ${e.status}")
        }
        val json = try {
            JSON.parseToJsonElement(body.toString(Charsets.UTF_8)) as? JsonObject
        } catch (e: Exception) {
            throw UpdateException(ErrorCode.UPD_03, detail = e.message)
        } ?: throw UpdateException(ErrorCode.UPD_03, detail = "не объект")
        val ok = json["success"]?.jsonPrimitive?.boolean == true
        val version = json["version"]?.jsonPrimitive?.contentOrNull
        val path = json["url"]?.jsonPrimitive?.contentOrNull
        if (!ok || version.isNullOrEmpty() || path.isNullOrEmpty()) throw UpdateException(ErrorCode.UPD_04)
        if (!isNewer(version, current)) return null

        val url = try {
            URI(origin).resolve(path)
        } catch (_: Exception) {
            throw UpdateException(ErrorCode.UPD_05, detail = path)
        }
        val site = URI(origin)
        // Same site, over HTTPS, and our own installer — nothing else is downloaded, let alone started.
        if (url.scheme != site.scheme || url.host != site.host || url.port != site.port) throw UpdateException(ErrorCode.UPD_06, detail = url.host)
        val name = java.net.URLDecoder.decode(url.path.substringAfterLast('/'), "UTF-8")
        val named = APK_NAME.matchEntire(name) ?: throw UpdateException(ErrorCode.UPD_07, detail = name)
        // The signature covers the name, so the version in it is the one that counts: an older installer, signed in its day,
        // must not come back as an update under a newer number.
        if (!isNewer(named.groupValues[1], current)) throw UpdateException(ErrorCode.UPD_08, detail = "$name под видом версии $version")

        val total = try {
            retry("размер установщика") { transport.size(url.toString()) }
        } catch (e: UpdateHttpException) {
            throw UpdateException(ErrorCode.UPD_09, mapOf("version" to version), "HTTP ${e.status}")
        }
        offered = Offer(version, url.toString(), name)
        return Found(version, total)
    }

    /** The installer on disk, whole and signed by us. [report]: bytes received so far, and how many there are. */
    suspend fun download(found: Found, report: (received: Long, total: Long) -> Unit): File {
        val pick = offered?.takeIf { it.version == found.version } ?: throw UpdateException(ErrorCode.UPD_10)
        dir.mkdirs()
        // What a pause left of this very installer is gone on from; anything else here is old.
        dir.listFiles()?.forEach { if (it.name != pick.name) it.delete() }
        val file = File(dir, pick.name)
        var out: FileOutputStream? = null
        try {
            var received = 0L
            var digest = MessageDigest.getInstance("SHA-256")
            var head = ByteArray(0)
            var expected = found.total
            val kept = file.length()
            if (kept > 0 && (found.total <= 0 || kept < found.total)) {
                file.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (head.size < 4) head += buf.copyOfRange(0, minOf(n, 4 - head.size))
                        digest.update(buf, 0, n)
                    }
                }
                received = kept
                out = FileOutputStream(file, true)
            } else {
                out = FileOutputStream(file)
            }
            // A connection that drops or stalls halfway costs the rest of the installer, not all of it: the next try asks for the bytes
            // from where this one stopped. A server that ignores the range sends the whole file again, and the file starts over.
            retry("установщик") {
                val from = received
                transport.download(
                    pick.url, from,
                    begin = { status, start, length ->
                        if (from > 0 && status == 200) {
                            received = 0
                            digest = MessageDigest.getInstance("SHA-256")
                            head = ByteArray(0)
                            out!!.close()
                            out = FileOutputStream(file)
                        } else if (from > 0 && (status != 206 || start != from)) {
                            throw UpdateHttpException(status, codedMessage(ErrorCode.UPD_09, mapOf("version" to pick.version)))
                        }
                        if (received == 0L && length > 0) expected = length
                    },
                    sink = { chunk, n ->
                        if (head.size < 4) head += chunk.copyOfRange(0, minOf(n, 4 - head.size))
                        out!!.write(chunk, 0, n)
                        digest.update(chunk, 0, n)
                        received += n
                        report(received, expected)
                    },
                )
                if (expected > 0 && received != expected) throw IOException(codedMessage(ErrorCode.UPD_11))
            }
            out!!.close()
            // An APK is a zip: «PK\u0003\u0004».
            if (head.size < 4 || head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte() || head[2] != 3.toByte() || head[3] != 4.toByte()) {
                throw UpdateException(ErrorCode.UPD_12)
            }
            // Last, and nothing is started before it: the file is ours only if our key signed exactly it.
            val sig = try {
                retry("подпись") { transport.get("${pick.url}.sig", MAX_SIG + 1) }
            } catch (e: UpdateHttpException) {
                throw UpdateException(ErrorCode.UPD_13, detail = "HTTP ${e.status}")
            }
            if (sig.size > MAX_SIG) throw UpdateException(ErrorCode.UPD_14, detail = "${sig.size} байт")
            if (!verifyUpdate(crypto, updateMessage(UPDATE_OS, pick.name, received, digest.digest().toHex()), sig.toString(Charsets.UTF_8), keys)) {
                throw UpdateException(ErrorCode.UPD_15)
            }
            return file
        } catch (e: Throwable) {
            runCatching { out?.close() }
            // A pause cancels: what came so far stays for the download to go on from.
            if (e !is CancellationException) file.delete()
            throw e
        }
    }

    /** Every request is made again when it fails (the server drops a few in a hundred), unless the server answered with a refusal. */
    private suspend fun <T> retry(what: String, block: suspend () -> T): T {
        var last: Exception? = null
        for (attempt in 1..tries) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateHttpException) {
                // 4xx is the server's answer, not a hiccup; 5xx and 429 are tried again.
                if (e.status in 400..499 && e.status != 429 && e.status != 408) throw e
                last = e
            } catch (e: IOException) {
                last = e
            }
            if (attempt < tries) {
                log("Обновление: $what — ${last?.message}; повтор ${attempt + 1} из $tries")
                pause(attempt)
            }
        }
        throw last ?: IOException(what)
    }
}
