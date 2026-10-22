package org.maeneko.senawg.core.config

import kotlinx.serialization.Serializable
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode

/** Same shapes and field names as the desktop's tunnels.json (src/shared/types.ts), so both read each other's data. */
@Serializable
data class AwgParams(
    val jc: Int,
    val jmin: Int,
    val jmax: Int,
    val s1: Int,
    val s2: Int,
    val h1: String,
    val h2: String,
    val h3: String,
    val h4: String,
    /** Newer AWG keys (s3, s4, i1–i5, …) passed through to UAPI verbatim, under their UAPI names. */
    val extra: Map<String, String>,
)

/** Which master key a tunnel belongs to and which of its servers it is. */
@Serializable
data class TunnelSource(val kind: String, val subId: String, val serverId: Int)

/** Public tunnel metadata. Private and preshared keys never appear here. */
@Serializable
data class Tunnel(
    val id: String,
    val name: String,
    val endpoint: String,
    val address: String,
    val dns: List<String>,
    val mtu: Int? = null,
    val allowedIps: List<String>,
    val peerPublicKey: String,
    val keepalive: Int? = null,
    val awg: AwgParams,
    val source: TunnelSource? = null,
)

@Serializable
data class TunnelSecrets(val privateKey: String, val presharedKey: String? = null)

data class ParsedTunnel(val tunnel: Tunnel, val secrets: TunnelSecrets)

/** A link or a config that cannot be imported, as the desktop's VpnLinkError: an error of the catalog (LNK, CFG). */
class VpnLinkError(code: ErrorCode, params: Map<String, String> = emptyMap(), detail: String? = null) : AppError(code, params, detail)

@Serializable
data class TunnelStats(val rxBytes: Long = 0, val txBytes: Long = 0, val lastHandshakeSec: Long = 0)
