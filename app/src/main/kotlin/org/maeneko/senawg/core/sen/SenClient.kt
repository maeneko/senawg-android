package org.maeneko.senawg.core.sen

import java.util.Base64
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Where and how to talk to one server: everything comes from the link, then from the last config. */
class SenServer(val addrs: List<SenAddr>, val tls: Boolean, val tlsPin: ByteArray?, val signPub: ByteArray)

class SenRequest(
    val method: String,
    val path: String,
    val body: JsonElement? = null,
    /** Signs the request string with the device's auth key. Absent: unsigned. */
    val sign: (suspend (message: String) -> ByteArray)? = null,
    /** Value of X-Sen-Device; absent for register, whose signature proves the key in its own body. */
    val device: Int? = null,
    /** Strictly increasing unix seconds; the caller keeps it durable (a replayed signature is refused). */
    val nextTs: (() -> Long)? = null,
    /** Per address; the default is for a request that matters, a preview wants an answer quickly or none. */
    val timeoutMs: Int = TIMEOUT_MS,
    val version: String,
)

class SenResponse(val status: Int, val data: JsonObject)

class RawResponse(val status: Int, val text: String)

/**
 * One HTTP exchange with one address. TLS here is not the web's: the certificate is self-signed, so no CA and no
 * host name are involved — only the SPKI hash from the link, checked during the handshake, before a byte of the
 * request (which carries the link's secret when registering) is sent. A failure to get an answer is a [SenError]
 * of code NETWORK (or PIN_MISMATCH); an answer, whatever its status, is returned.
 */
interface SenTransport {
    suspend fun send(server: SenServer, addr: SenAddr, method: String, path: String, headers: Map<String, String>, payload: ByteArray, timeoutMs: Int): RawResponse
}

const val TIMEOUT_MS = 10_000
const val MAX_BODY = 1 shl 20

private val base64Url = Base64.getUrlEncoder().withoutPadding()

class SenClient(private val transport: SenTransport, private val crypto: SenCrypto) {
    /**
     * One signed exchange with the server. The addresses are tried in order, and only a failure to get an answer
     * moves on to the next: an answer, even a refusal, is the server speaking. The answer must carry the server's
     * signature — over plain HTTP that is the only thing standing between the config and a MITM — and echo the
     * request it answers, so that a genuine signed answer to another request cannot be replayed.
     */
    suspend fun request(server: SenServer, req: SenRequest): SenResponse {
        val payload = req.body?.let { Json.encodeToString(JsonElement.serializer(), it).toByteArray(Charsets.UTF_8) } ?: ByteArray(0)
        var last = SenError(SenErrorCode.NETWORK)
        for (addr in server.addrs) {
            val headers = LinkedHashMap<String, String>()
            headers["X-Sen-Version"] = req.version
            if (payload.isNotEmpty()) headers["Content-Type"] = "application/json"
            var ts: Long? = null
            // A request made before there is a device (peek) is not signed: the link's secret in its body is the credential.
            if (req.sign != null && req.nextTs != null) {
                ts = req.nextTs.invoke()
                headers["X-Sen-Ts"] = ts.toString()
                headers["X-Sen-Sig"] = base64Url.encodeToString(req.sign.invoke(requestSigString(req.method, req.path, ts, payload)))
            }
            if (req.device != null) headers["X-Sen-Device"] = req.device.toString()

            val raw = try {
                transport.send(server, addr, req.method, req.path, headers, payload, req.timeoutMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SenError) {
                last = e
                continue
            } catch (e: Exception) {
                last = SenError(SenErrorCode.NETWORK, e.message)
                continue
            }
            val envelope = try {
                Json.parseToJsonElement(raw.text) as? JsonObject
            } catch (_: Exception) {
                null
            }
            if (envelope == null) {
                last = SenError(SenErrorCode.BAD_RESPONSE, "HTTP ${raw.status}")
                continue
            }
            val body = envelope["body"].string()
            if (!verifyResponse(crypto, body, envelope["sig"].string(), server.signPub)) {
                last = SenError(SenErrorCode.BAD_SIGNATURE)
                continue
            }
            val data = try {
                Json.parseToJsonElement(body!!) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: throw SenError(SenErrorCode.BAD_RESPONSE)
            // The echo is only present when the request had the header it echoes.
            val echoedTs = data["ts"].integer()
            val echoedDevice = data["device"].integer()
            if ((ts != null && echoedTs != null && echoedTs != ts) || (req.device != null && echoedDevice != null && echoedDevice != req.device.toLong())) {
                last = SenError(SenErrorCode.BAD_RESPONSE, "ответ не на этот запрос")
                continue
            }
            if (raw.status in 200..299) return SenResponse(raw.status, data)
            val code = data["error"].string()?.let { SERVER_ERRORS[it] }
            throw SenError(code ?: SenErrorCode.UNAVAILABLE, if (code == null) "HTTP ${raw.status}" else null)
        }
        throw last
    }
}
