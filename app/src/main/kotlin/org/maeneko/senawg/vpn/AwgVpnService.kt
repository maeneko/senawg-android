package org.maeneko.senawg.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maeneko.senawg.MainActivity
import org.maeneko.senawg.R
import org.maeneko.senawg.SenawgApp
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.TunnelStats
import org.maeneko.senawg.core.config.buildUapiSet
import org.maeneko.senawg.core.config.parseStats
import org.maeneko.senawg.core.config.splitEndpoint
import org.maeneko.senawg.core.settings.isIpAddress
import org.maeneko.senawg.core.tunnel.ActiveTunnel
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.core.tunnel.TunnelStatus
import org.maeneko.senawg.core.tunnel.UserCancelledException
import org.maeneko.senawg.mobile.Callbacks
import org.maeneko.senawg.mobile.Mobile

/**
 * The VPN interface and the engine on it. A foreground service for as long as a tunnel is up; the connect, switch and
 * watch logic is the TunnelManager's, which reaches this through [ServiceBackend].
 */
class AwgVpnService : VpnService() {
    companion object {
        const val ACTION_START = "org.maeneko.senawg.START"
        const val ACTION_DISCONNECT = "org.maeneko.senawg.DISCONNECT"
        private const val CHANNEL = "vpn"
        private const val NOTIFICATION_ID = 1

        private val _instance = MutableStateFlow<AwgVpnService?>(null)

        /** The running service; null while there is none. */
        val instance: StateFlow<AwgVpnService?> = _instance
    }

    private val graph get() = (application as SenawgApp).graph
    private var engine: org.maeneko.senawg.mobile.Tunnel? = null
    private var activeName: String? = null
    private var lastNetwork: android.net.Network? = null
    private var rebindJob: Job? = null
    private var stateJob: Job? = null

    /** Set once the service is shutting down: a late state update must not post its notification again. */
    @Volatile private var stopped = false

    override fun onCreate() {
        super.onCreate()
        _instance.value = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_vpn), NotificationManager.IMPORTANCE_LOW))
        // Within seconds of startForegroundService(): the system kills a service that does not.
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(getString(R.string.notif_connecting)),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0,
        )
        graph.network.setListener { graph.scope.launch { onNetworkChanged() } }
        stateJob = graph.scope.launch { graph.manager.state.collect(::render) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> graph.scope.launch { graph.disconnect() }
            // Always-on VPN: the system starts us at boot or after a crash, with no screen to ask anything on.
            SERVICE_INTERFACE -> graph.scope.launch { graph.connectLast() }
            // No intent at all: the system killed the process (memory, a battery saver) and is starting the service again.
            null -> graph.scope.launch { restore() }
        }
        return START_STICKY
    }

    /**
     * After the process was killed with the tunnel up: bring it back if the person had not turned it off and the system's
     * VPN permission is still ours; otherwise this service has nothing to do.
     */
    private suspend fun restore() {
        if (graph.manager.state.value.activeId != null) return
        if (!graph.settings.current().wantedUp || prepare(this) != null) {
            shutdown()
            return
        }
        graph.log.info("Система остановила SenAWG — поднимаю VPN снова")
        graph.connectLast()
    }

    override fun onRevoke() {
        graph.revoked()
        // Another VPN took over, or the user withdrew the permission: the interface is already gone.
        graph.manager.onRevoked("Система отключила VPN: другое приложение заняло его или разрешение отозвано")
        shutdown()
    }

    override fun onDestroy() {
        stateJob?.cancel()
        graph.network.setListener(null)
        engine?.stop()
        engine = null
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        if (_instance.value === this) _instance.value = null
        super.onDestroy()
    }

    /** Brings the tunnel up on a new interface; with [replace], the running one is stopped once the new one is. */
    suspend fun up(tunnel: Tunnel, secrets: TunnelSecrets, replace: Boolean): ActiveTunnel {
        try {
            val endpointIp = resolveEndpoint(tunnel.endpoint)
            val uapi = buildUapiSet(tunnel, secrets, endpointIp)
            val fd = withContext(Dispatchers.IO) {
                val pfd = configure(tunnel).establish() ?: throw UserCancelledException()
                pfd.detachFd() // the engine owns the descriptor from here on
            }
            val started = withContext(Dispatchers.IO) { Mobile.start(fd, uapi, true, EngineCallbacks()) }
            engine?.stop()
            engine = started
            activeName = tunnel.name
            lastNetwork = graph.network.best()
            setUnderlyingNetworks(lastNetwork?.let { arrayOf(it) })
            return ActiveTunnel(tunnel.id, "tun", endpointIp, System.currentTimeMillis())
        } catch (e: Exception) {
            // A failed connect, or a failed switch, leaves nothing running.
            shutdown()
            throw e
        }
    }

    suspend fun stats(): TunnelStats {
        val running = checkNotNull(engine) { "Туннель не запущен" }
        return withContext(Dispatchers.Default) { parseStats(running.uapi()) }
    }

    /** Stops the engine and the service. */
    fun shutdown() {
        stopped = true
        engine?.stop()
        engine = null
        activeName = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun resolveEndpoint(endpoint: String): String = withContext(Dispatchers.IO) {
        val host = splitEndpoint(endpoint).first
        if (isIpAddress(host)) return@withContext host
        // With the VPN up the default network is the VPN itself: the lookup goes out on the physical one.
        val network = graph.network.best()
        val all = try {
            if (network != null) network.getAllByName(host) else InetAddress.getAllByName(host)
        } catch (e: java.net.UnknownHostException) {
            throw IllegalStateException(if (network == null) "Нет подключения к интернету" else "Не удалось найти сервер $host: проверьте адрес и интернет")
        }
        (all.firstOrNull { it is Inet4Address } ?: all.first()).hostAddress!!
    }

    private fun configure(tunnel: Tunnel): Builder {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Builder().setSession(tunnel.name).setMtu(tunnel.mtu ?: 1280).setConfigureIntent(open)
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        for (a in tunnel.address.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
            val (ip, prefix) = cidr(a)
            b.addAddress(ip, prefix)
        }
        tunnel.dns.forEach { b.addDnsServer(it) }
        var v4Default = false
        var v6Default = false
        for (r in tunnel.allowedIps) {
            val (ip, prefix) = cidr(r)
            b.addRoute(ip, prefix)
            if (prefix == 0) if (':' in ip) v6Default = true else v4Default = true
        }
        // A full tunnel for one family must not leave the other one outside it.
        if (v4Default && !v6Default) b.addRoute("::", 0)
        if (v6Default && !v4Default) b.addRoute("0.0.0.0", 0)
        return b
    }

    private fun cidr(text: String): Pair<String, Int> {
        val slash = text.indexOf('/')
        val ip = if (slash < 0) text else text.substring(0, slash)
        val prefix = if (slash < 0) (if (':' in ip) 128 else 32) else text.substring(slash + 1).toInt()
        return ip to prefix
    }

    private inner class EngineCallbacks : Callbacks {
        override fun protect(fd: Int): Boolean = this@AwgVpnService.protect(fd)
        override fun log(level: Int, line: String) = graph.engineLog.line(level, line)
    }

    /** The physical network changed: tell the system which one the tunnel rides on, and reopen the engine's sockets. */
    private fun onNetworkChanged() {
        val running = engine ?: return
        val best = graph.network.best()
        if (best == lastNetwork) return
        lastNetwork = best
        setUnderlyingNetworks(best?.let { arrayOf(it) })
        rebindJob?.cancel()
        rebindJob = graph.scope.launch {
            delay(500) // one change of network is several callbacks
            try {
                withContext(Dispatchers.IO) { running.rebind() }
                graph.log.info("Сеть изменилась — соединение с сервером переоткрыто")
            } catch (e: Exception) {
                graph.log.warn("Не удалось переоткрыть соединение после смены сети: ${e.message}")
            }
        }
    }

    private fun render(state: AppState) {
        if (stopped) return
        val active = state.tunnels.find { it.id == state.activeId } ?: return
        val status = state.states[active.id]?.status
        val text = when {
            state.degraded != null -> state.degraded
            status == TunnelStatus.UP -> "${getString(R.string.notif_connected)} · ${active.name}"
            else -> "${getString(R.string.notif_connecting)} ${active.name}"
        }
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, AwgVpnService::class.java).setAction(ACTION_DISCONNECT), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentTitle("SenAWG")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.notif_disconnect), stop)
            .build()
    }
}
