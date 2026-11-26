package org.maeneko.senawg.core.sen

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One server of a master key, as the subscription endpoint describes it. */
data class SenServerConfig(
    val id: Int,
    val name: String,
    val endpoint: String,
    val serverPub: String,
    val psk: String,
    /** «10.9.0.5/32» */
    val address: String,
    val dns: List<String>,
    /** «25» or, for 3.1, a range like «25-35». */
    val keepalive: String,
    val mtu: Int?,
    val gen: String,
    /** Obfuscation parameters under their .conf names; no empty values. */
    val awg: Map<String, String>,
)

/** Why the server stopped a key: its plan ended, its traffic ran out, or the panel/API said so. */
@Serializable
enum class BlockReason {
    @SerialName("expired") EXPIRED,
    @SerialName("traffic") TRAFFIC,
    @SerialName("manual") MANUAL,
    @SerialName("api") API,
}

/**
 * The plan's end and traffic, only for a key the server limits. Every field is optional: null is «the server did not
 * say». [expiresAtMs] is epoch ms — the wire's `expires_at` is unix seconds, and 0 there means «no end date».
 */
@Serializable
data class SenLimits(
    val expiresAtMs: Long? = null,
    val limitBytes: Long? = null,
    val usedBytes: Long? = null,
    val blocked: BlockReason? = null,
)

/**
 * The answer of GET /sub/v1/config (and of register and rekey), after its signature has been checked. [limits] is
 * absent while the server limits nothing: a plain key's config carries none of those fields at all.
 */
data class SenConfig(
    val rev: String,
    val rekey: Boolean,
    val endpoints: List<String>,
    val servers: List<SenServerConfig>,
    val limits: SenLimits? = null,
)

/**
 * `ok`: the last exchange worked; `offline`: the server did not answer (the saved config still works);
 * `revoked`: the server no longer knows this device or key, and nothing more is asked of it.
 */
@Serializable
enum class SubscriptionStatus {
    @SerialName("ok") OK,
    @SerialName("offline") OFFLINE,
    @SerialName("revoked") REVOKED,
}

@Serializable
class TunnelRef(val tunnelId: String, val pskHash: String)

@Serializable
class StoredAddr(val host: String, val port: Int)

/**
 * A master key on this device, in the desktop's subscriptions.json shape. Public facts only: the auth key is in the
 * secret store under [authKeyId], each tunnel's WireGuard keys under the tunnel's id, and the preshared keys with
 * them — none of that is here, which is also why the last config is not kept.
 */
@Serializable
data class Subscription(
    val id: String,
    /** sha256(signPub ‖ secret), hex: recognises the same link pasted twice without keeping the secret. */
    val linkId: String,
    val name: String,
    /** Where the link pointed: the fallback when [endpoints] (from the last config) are all unreachable. */
    val addrs: List<StoredAddr>,
    val tls: Boolean,
    /** base64 */
    val tlsPin: String? = null,
    /** base64 */
    val signPub: String,
    /** The server's number for this device (X-Sen-Device). */
    val device: Int,
    /** Last `ts` sent; the next one is above it, so a retried request never repeats a signature. */
    val lastTs: Long,
    /** The rev the tunnels were built from. A different one from the server means the settings changed. */
    val appliedRev: String,
    /** «host:port» from the last config, tried before the link's own addresses. */
    val endpoints: List<String>,
    /** The plan's end and traffic from the last answer that carried them; null while the server limits nothing. */
    val limits: SenLimits? = null,
    val status: SubscriptionStatus,
    val checkedAt: Long,
    /** server id → the tunnel that shows it. */
    val tunnels: Map<Int, TunnelRef>,
    /** The MA7 account from the link (`sen://…#ma7_…`), for «Профиль». */
    val login: String? = null,
)

/** Where the auth key is kept: the same secret store as the tunnel keys. */
fun authKeyId(subId: String): String = "sen-$subId"

/** A sen:// master key as the UI sees it: no secrets, no addresses to poll. */
data class SubscriptionView(
    val id: String,
    val name: String,
    val status: SubscriptionStatus,
    /** The server changed the settings of a running tunnel; they apply on the next connect. */
    val pendingRev: Boolean,
    /** The link had no TLS: the config crosses the network in the clear (signed, but readable). */
    val plain: Boolean,
    /** Epoch ms of the last answer from the server; 0 before the first. */
    val checkedAt: Long,
    val login: String? = null,
    /** The plan's end and traffic, [SenLimits.expiresAtMs] in ms; null for a key the server does not limit. */
    val limits: SenLimits? = null,
)

/** How many of a master key's device slots are taken, this device included. */
data class KeyBindings(val used: Int, val limit: Int)

/** A device registered with a master key, as the key's server lists them. */
@Serializable
data class KeyDevice(
    val id: Int,
    val name: String,
    val platform: String,
    /** The app's version on that device; empty for an app that did not report one. */
    val version: String,
    /** Unix seconds. */
    val createdAt: Long,
    /** Unix seconds of its last request to the server; null if it never asked. */
    val lastSeen: Long?,
    /** This device. */
    val current: Boolean,
)

@Serializable
data class KeyDevices(val limit: Int, val devices: List<KeyDevice>)

/** The last list of a key's devices, and when it came (ms): «Ключ» shows it at once and asks again only once it is old. */
@Serializable
data class CachedDevices(val devices: KeyDevices, val at: Long)

/** What a sen:// link says about itself before anything is sent. */
data class MasterKeyPreview(val name: String, val address: String, val tls: Boolean)

/** A master key the server revoked for good, and when this device heard of it: for a notice on the main screen. */
data class RevokedKey(val id: String, val name: String, val at: Long)

/** The login alone, for showing and copying: the token never goes on screen. */
fun accountName(login: String): String {
    val dot = login.indexOf('.')
    return if (dot > 0) login.substring(0, dot) else login
}

/** Whether the link carried an access token — the key to promo codes, payment and reports. */
fun hasAccessToken(login: String): Boolean = accountName(login) != login
