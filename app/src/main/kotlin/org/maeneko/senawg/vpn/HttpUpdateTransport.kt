package org.maeneko.senawg.vpn

import android.net.Network
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.maeneko.senawg.core.update.UpdateHttpException
import org.maeneko.senawg.core.update.UpdateTransport

/**
 * The updates over HttpURLConnection. A request leaves by the physical network when there is one — so a new version can be had
 * when the tunnel itself is what is broken — and by the system's own route when another VPN does not let the app around it.
 * Redirects are not followed: the file is where the site said it is, or nowhere.
 */
class HttpUpdateTransport(private val network: () -> Network?) : UpdateTransport {
    private fun <T> viaNetwork(block: (Network?) -> T): T {
        val net = network()
        return try {
            block(net)
        } catch (e: IOException) {
            if (net == null || !bindingDenied(e)) throw e
            block(null)
        }
    }

    private fun open(url: String, net: Network?, method: String = "GET"): HttpURLConnection {
        val u = URL(url)
        val c = (net?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.setRequestProperty("Connection", "close")
        return c
    }

    private fun check(c: HttpURLConnection): Int {
        val status = c.responseCode
        if (status !in 200..299) throw UpdateHttpException(status, "status $status")
        return status
    }

    override suspend fun get(url: String, max: Int): ByteArray = withContext(Dispatchers.IO) {
        viaNetwork { net ->
            val c = open(url, net)
            try {
                check(c)
                c.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > max) throw IOException("ответ слишком большой")
                    }
                    out.toByteArray()
                }
            } finally {
                c.disconnect()
            }
        }
    }

    override suspend fun size(url: String): Long = withContext(Dispatchers.IO) {
        viaNetwork { net ->
            val c = open(url, net, "HEAD")
            try {
                check(c)
                c.contentLengthLong.coerceAtLeast(0)
            } finally {
                c.disconnect()
            }
        }
    }

    override suspend fun download(url: String, from: Long, begin: (Int, Long, Long) -> Unit, sink: (ByteArray, Int) -> Unit) {
        withContext(Dispatchers.IO) {
            val job = coroutineContext[Job]
            viaNetwork { net ->
                val c = open(url, net)
                if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
                try {
                    val status = check(c)
                    // «bytes 1000-9999/10000»: where the body starts; a plain 200 starts at the beginning.
                    val start = if (status == 206) Regex("^bytes (\\d+)-").find(c.getHeaderField("Content-Range").orEmpty())?.groupValues?.get(1)?.toLong() ?: -1L else 0L
                    begin(status, start, c.contentLengthLong)
                    c.inputStream.use { input ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            // A pause: stop at the next piece rather than reading the rest for nothing.
                            job?.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            sink(buf, n)
                        }
                    }
                } finally {
                    c.disconnect()
                }
            }
        }
    }
}
