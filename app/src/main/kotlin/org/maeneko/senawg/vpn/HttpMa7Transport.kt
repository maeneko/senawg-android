package org.maeneko.senawg.vpn

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.ma7.MA7_ORIGIN
import org.maeneko.senawg.core.ma7.Ma7Error
import org.maeneko.senawg.core.ma7.Ma7Response
import org.maeneko.senawg.core.ma7.Ma7Transport

private const val TIMEOUT_MS = 15_000
private const val MAX_BODY = 4 * 1024 * 1024

/** POST /api/page/<route> on MA7's site with the system's trust and routing: the same way the desktop's net.fetch goes. */
class HttpMa7Transport(private val origin: String = MA7_ORIGIN) : Ma7Transport {
    companion object {
        /** Debug builds point MA7 at a test server; null in a release. */
        @Volatile var originOverride: String? = null
    }

    override suspend fun post(path: String, body: JsonObject): Ma7Response = coroutineScope {
        val conn = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>()
        val work = async(Dispatchers.IO) {
            try {
                val c = (URL("${originOverride ?: origin}/api/page/$path").openConnection() as HttpURLConnection).also { conn.set(it) }
                exchange(c, body)
            } catch (e: IOException) {
                throw Ma7Error(ErrorCode.MA7_01, detail = e.message ?: e.javaClass.simpleName)
            }
        }
        try {
            work.await()
        } catch (e: CancellationException) {
            conn.get()?.disconnect()
            throw e
        }
    }

    private fun exchange(c: HttpURLConnection, body: JsonObject): Ma7Response {
        try {
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            c.requestMethod = "POST"
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.doOutput = true
            c.setFixedLengthStreamingMode(payload.size)
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(payload) }
            val status = c.responseCode
            val text = (if (status >= 400) c.errorStream else c.inputStream)?.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BODY) throw IOException("ответ слишком большой")
                }
                out.toString(Charsets.UTF_8.name())
            }.orEmpty()
            val data = try { Json.parseToJsonElement(text) as? JsonObject } catch (_: Exception) { null }
            return Ma7Response(status, data)
        } finally {
            c.disconnect()
        }
    }
}
