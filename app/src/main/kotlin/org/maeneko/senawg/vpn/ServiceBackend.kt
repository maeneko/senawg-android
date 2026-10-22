package org.maeneko.senawg.vpn

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.TunnelStats
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.tunnel.ActiveTunnel
import org.maeneko.senawg.core.tunnel.TunnelBackend
import org.maeneko.senawg.core.tunnel.UserCancelledException

/** The manager's [TunnelBackend] on Android: starts the VPN service when it is needed and talks to it. */
class ServiceBackend(private val app: Application, network: NetworkMonitor) : TunnelBackend {
    override val networkAvailable: StateFlow<Boolean> = network.available

    private suspend fun service(): AwgVpnService {
        AwgVpnService.instance.value?.let { return it }
        ContextCompat.startForegroundService(app, Intent(app, AwgVpnService::class.java).setAction(AwgVpnService.ACTION_START))
        return try {
            withTimeout(5000) { AwgVpnService.instance.filterNotNull().first() }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            throw AppError(ErrorCode.TUN_15, detail = "служба не ответила за 5 с")
        }
    }

    override suspend fun up(tunnel: Tunnel, secrets: TunnelSecrets, replace: Boolean): ActiveTunnel {
        // The permission is asked on screen before this; here it only guards against one withdrawn since.
        if (VpnService.prepare(app) != null) throw UserCancelledException()
        return service().up(tunnel, secrets, replace)
    }

    override suspend fun down(active: ActiveTunnel) {
        AwgVpnService.instance.value?.shutdown()
        // Until the old service is gone a new connect would find it and be taken down with it.
        withTimeoutOrNull(3000) { AwgVpnService.instance.first { it == null } }
    }

    override suspend fun stats(active: ActiveTunnel): TunnelStats =
        checkNotNull(AwgVpnService.instance.value) { "Служба VPN не запущена" }.stats()
}
