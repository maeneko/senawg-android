package org.maeneko.senawg.core.tunnel

import kotlinx.coroutines.flow.StateFlow
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.TunnelStats
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode

enum class TunnelStatus { DOWN, CONNECTING, UP, ERROR }

data class TunnelState(
    val id: String,
    val status: TunnelStatus,
    val error: String? = null,
    val stats: TunnelStats? = null,
    /** Epoch ms when the current run of fresh handshakes began; null until the first one. */
    val since: Long? = null,
)

data class AppState(
    val tunnels: List<Tunnel> = emptyList(),
    val states: Map<String, TunnelState> = emptyMap(),
    /** Tunnel currently running (or starting), if any. */
    val activeId: String? = null,
    /** A connect/disconnect is in flight — the UI should not start another one. */
    val busy: Boolean = false,
    /** The in-flight connect replaces a running tunnel (server switch). */
    val switching: Boolean = false,
    /** A message when the tunnel is up but something is wrong (no network, nothing passes); null otherwise. */
    val degraded: String? = null,
)

class ActiveTunnel(val id: String, val iface: String, val endpointIp: String? = null, val startedAt: Long = 0)

/** The user refused what the connect needed (the system's VPN permission). Not an error to put in the journal. */
class UserCancelledException : AppError(ErrorCode.PRM_01)

/** A hook's «no»: the connect is not made (a master key whose server has been silent too long). Shown on the card, and in the journal. */
class ConnectRefused(code: ErrorCode, detail: String? = null) : AppError(code, detail = detail)

/** What the manager needs from the platform: the tunnel itself. Android's implementation lives in the VPN service. */
interface TunnelBackend {
    /** Brings the tunnel up, replacing the running one when [replace]. On failure nothing is left running. */
    suspend fun up(tunnel: Tunnel, secrets: TunnelSecrets, replace: Boolean): ActiveTunnel

    suspend fun down(active: ActiveTunnel)

    /** Counters of the running tunnel; throws when the engine is gone. */
    suspend fun stats(active: ActiveTunnel): TunnelStats

    /** False while the device has no network to carry the tunnel's packets. */
    val networkAvailable: StateFlow<Boolean>
}

interface TunnelRepository {
    fun tunnels(): List<Tunnel>
    fun secrets(id: String): TunnelSecrets?
}

/** What a master key (sen://) needs to know about a tunnel's life; none of it applies to a vpn:// key. */
class TunnelHooks(
    /** Before a connect is made: a chance to fetch the newest settings. Its errors never stop the connect, but a [ConnectRefused]. */
    val beforeConnect: (suspend (id: String) -> Unit)? = null,
    /** The handshake of [id] went stale, or never came within STALE_FIRST_MS of connecting. Once per connection. */
    val onStale: (suspend (id: String) -> Unit)? = null,
)
