package org.maeneko.senawg.vpn

import android.net.Network
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.maeneko.senawg.core.sen.MAX_BODY
import org.maeneko.senawg.core.sen.RawResponse
import org.maeneko.senawg.core.sen.SenAddr
import org.maeneko.senawg.core.sen.SenError
import org.maeneko.senawg.core.sen.SenErrorCode
import org.maeneko.senawg.core.sen.SenServer
import org.maeneko.senawg.core.sen.SenTransport

/**
 * The /sub/v1 exchange over HttpURLConnection. The request leaves by [network] (the physical one, when there is one),
 * so it goes around the tunnel: the settings of a master key are fetched even when the tunnel they describe is the
 * thing that is not working.
 *
 * TLS is the key's own: the server's certificate is self-signed, so there is no chain and no host name to check, only
 * the SPKI hash from the link, compared during the handshake — before the request is written.
 */
class HttpSenTransport(private val network: () -> Network?) : SenTransport {
    override suspend fun send(
        server: SenServer,
        addr: SenAddr,
        method: String,
        path: String,
        headers: Map<String, String>,
        payload: ByteArray,
        timeoutMs: Int,
    ): RawResponse = coroutineScope {
        val conn = java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>()
        val pin = PinTrust(server.tlsPin)
        val work = async(Dispatchers.IO) {
            fun attempt(net: Network?): RawResponse {
                val c = open(server, addr, path, pin, net).also { conn.set(it) }
                return exchange(c, method, headers, payload, timeoutMs)
            }
            try {
                val net = network()
                try {
                    attempt(net)
                } catch (e: IOException) {
                    // Another VPN that lets no app around it refuses the binding to the physical network. Then the request
                    // goes where the system sends it — through that VPN, as for every other app.
                    if (net == null || !bindingDenied(e)) throw e
                    attempt(null)
                }
            } catch (e: IOException) {
                if (pin.mismatch) throw SenError(SenErrorCode.PIN_MISMATCH)
                throw SenError(SenErrorCode.NETWORK, e.message ?: e.javaClass.simpleName)
            }
        }
        try {
            work.await()
        } catch (e: CancellationException) {
            // A blocked socket does not look at cancellation; closing it does.
            conn.get()?.disconnect()
            throw e
        }
    }

    private fun open(server: SenServer, addr: SenAddr, path: String, pin: PinTrust, net: Network?): HttpURLConnection {
        val host = if (addr.host.contains(':')) "[${addr.host}]" else addr.host
        val url = URL("${if (server.tls) "https" else "http"}://$host:${addr.port}$path")
        val conn = (net?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        if (conn is HttpsURLConnection) {
            val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(pin), SecureRandom()) }
            conn.sslSocketFactory = ctx.socketFactory
            conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        }
        return conn
    }

    private fun exchange(conn: HttpURLConnection, method: String, headers: Map<String, String>, payload: ByteArray, timeoutMs: Int): RawResponse {
        try {
            conn.requestMethod = method
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Connection", "close")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (payload.isNotEmpty()) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(payload.size)
                conn.outputStream.use { it.write(payload) }
            }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val text = stream?.use { s ->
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
            return RawResponse(status, text)
        } finally {
            conn.disconnect()
        }
    }
}

/** «Binding socket to network 107 failed: EPERM (Operation not permitted)»: the system will not let this app leave by that network. */
internal fun bindingDenied(e: IOException): Boolean = e.message.orEmpty().let { "Binding socket to network" in it && "EPERM" in it }

/** Accepts exactly the certificate whose SPKI hashes to [pin]; with no pin (a plain-HTTP key) nothing is accepted. */
private class PinTrust(private val pin: ByteArray?) : X509TrustManager {
    @Volatile var mismatch = false

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val spki = chain.firstOrNull()?.publicKey?.encoded
        val actual = spki?.let { MessageDigest.getInstance("SHA-256").digest(it) }
        if (pin == null || actual == null || !MessageDigest.isEqual(actual, pin)) {
            mismatch = true
            throw CertificateException("pin mismatch")
        }
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("no client auth")
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
