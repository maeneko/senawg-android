package org.maeneko.senawg.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.maeneko.senawg.MainActivity
import org.maeneko.senawg.R
import org.maeneko.senawg.SenawgApp
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.TunnelStats
import org.maeneko.senawg.core.config.buildUapiSet
import org.maeneko.senawg.core.settings.DohMode
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.maeneko.senawg.core.config.parseStats
import org.maeneko.senawg.core.config.splitEndpoint
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.logMessage
import org.maeneko.senawg.core.format.plural
import org.maeneko.senawg.core.routing.AppRouting
import org.maeneko.senawg.core.routing.BuilderRoutes
import org.maeneko.senawg.core.routing.RoutingPlan
import org.maeneko.senawg.core.routing.VIRTUAL_DNS
import org.maeneko.senawg.core.routing.builderRoutes
import org.maeneko.senawg.core.routing.engineOptions
import org.maeneko.senawg.core.routing.parseRouteSpec
import org.maeneko.senawg.core.routing.planRouting
import org.maeneko.senawg.core.routing.androidRoutingKey
import org.maeneko.senawg.core.settings.isIpAddress
import org.maeneko.senawg.core.tunnel.ActiveTunnel
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.core.tunnel.TunnelStatus
import org.maeneko.senawg.core.tunnel.UserCancelledException
import org.maeneko.senawg.core.tunnel.engineError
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

        /** How many missing package names one journal line carries: a long set stays readable, the count tells the rest. */
        private const val MISSING_SHOWN = 6

        /** Debug builds can pretend to be older than Android 13, to try the way routes are computed there. */
        @Volatile var forceLegacyRoutes = false

        /** Debug builds can try other pauses after the engine moves to a new interface; -1 is the engine's own. */
        @Volatile var settleMs = -1

        /** Builder.excludeRoute exists from Android 13; before that «all but these» is spelled out as networks. */
        private val NATIVE_EXCLUDE get() = Build.VERSION.SDK_INT >= 33 && !forceLegacyRoutes

        private val _instance = MutableStateFlow<AwgVpnService?>(null)

        /** The running service; null while there is none. */
        val instance: StateFlow<AwgVpnService?> = _instance
    }

    private val graph get() = (application as SenawgApp).graph
    private var engine: org.maeneko.senawg.mobile.Tunnel? = null
    private var activeName: String? = null

    /** What the interface is built from, kept to build it again when the engine asks for other routes. */
    private class Session(val tunnel: Tunnel, val apps: AppRouting)
    @Volatile private var session: Session? = null
    private var lastNetwork: android.net.Network? = null
    private var rebindJob: Job? = null
    private var stateJob: Job? = null

    /** What the last network callback said: the keys are renewed when the network comes back, not on every change. */
    private var hadNetwork = true

    /** Set once the service is shutting down: a late state update must not post its notification again. */
    @Volatile private var stopped = false

    /**
     * The rule packages this phone did not have when the interface was last built, as they went to the journal. A set
     * travels between phones, and a name that never matches is worth knowing about; but a reconnect on the same rules is
     * not news, so only a change of this list is written. The list is a fact about the rules, not about the connection.
     */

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
        hadNetwork = graph.network.available.value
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
        graph.manager.onRevoked(logMessage(ErrorCode.TUN_16))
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
            val plan = planRouting(graph.settings.current().routing, packageName)
            for (w in plan.warnings) graph.log.warn("Маршрутизация: $w")
            val options = plan.engine?.let {
                val tunnelV6 = tunnel.address.contains(':') && tunnel.allowedIps.any { a -> a.startsWith("::/") }
                Json.encodeToString(engineOptions(it, tunnel.dns, graph.network.dnsServers(), tunnelV6, endpointIp, NATIVE_EXCLUDE, settleMs))
            }.orEmpty()
            val routes = if (options.isEmpty()) null else builderRoutes(parseRouteSpec(Mobile.initialRoutes(options)), NATIVE_EXCLUDE)
            session = Session(tunnel, plan.apps)
            val fd = withContext(Dispatchers.IO) {
                val pfd = configure(tunnel, plan.apps, routes).establish() ?: throw UserCancelledException()
                pfd.detachFd() // the engine owns the descriptor from here on
            }
            val started = withContext(Dispatchers.IO) {
                try {
                    Mobile.start(fd, uapi, true, options, EngineCallbacks())
                } catch (e: Exception) {
                    throw engineError(e)
                }
            }
            if (options.isNotEmpty()) graph.log.info("Маршрутизация по правилам: ${plan.engine?.rules?.size ?: 0}")
            engine?.stop()
            engine = started
            activeName = tunnel.name
            graph.appliedRouting.value = androidRoutingKey(graph.settings.current().routing)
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
        session = null
        activeName = null
        graph.appliedRouting.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun resolveEndpoint(endpoint: String): String = withContext(Dispatchers.IO) {
        val host = splitEndpoint(endpoint).first
        if (isIpAddress(host)) return@withContext host
        // «Сеть» → DoH: the endpoint's name is looked up over HTTPS, on the physical network, before the system's resolver
        // is asked. When the DoH server cannot answer, the plain lookup below still brings the tunnel up.
        val settings = graph.settings.current()
        if (settings.doh != DohMode.OFF) dohLookup(host, settings)?.let { return@withContext it }
        // With the VPN up the default network is the VPN itself: the lookup goes out on the physical one.
        val network = graph.network.best()
        val all = try {
            if (network != null) network.getAllByName(host) else InetAddress.getAllByName(host)
        } catch (e: java.net.UnknownHostException) {
            throw if (network == null) AppError(ErrorCode.NET_01, detail = host) else AppError(ErrorCode.NET_02, mapOf("host" to host), e.message)
        }
        (all.firstOrNull { it is Inet4Address } ?: all.first()).hostAddress!!
    }

    /** One A-record question to a DoH server (`application/dns-json`), answered by Cloudflare or the user's own URL. */
    private fun dohLookup(host: String, settings: org.maeneko.senawg.core.settings.UiSettings): String? = runCatching {
        val base = when (settings.doh) {
            DohMode.CLOUDFLARE -> "https://1.1.1.1/dns-query"
            DohMode.CUSTOM -> settings.dohUrl
            DohMode.OFF -> return null
        }
        val url = java.net.URL("$base?name=" + java.net.URLEncoder.encode(host, "UTF-8") + "&type=A")
        val network = graph.network.best()
        val conn = (network?.openConnection(url) ?: url.openConnection()) as java.net.HttpURLConnection
        try {
            conn.setRequestProperty("accept", "application/dns-json")
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            val answer = Json.parseToJsonElement(body).jsonObject["Answer"]?.jsonArray
            answer?.firstNotNullOfOrNull { it.jsonObject["data"]?.jsonPrimitive?.content?.takeIf(::isIpAddress) }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    /**
     * The interface: the tunnel's address, and either the routes the key allows (everything it names goes in) or, when the engine
     * routes by name, the routes it asked for with only the virtual resolver as DNS.
     */
    private fun configure(tunnel: Tunnel, apps: AppRouting, routing: BuilderRoutes?): Builder {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Builder().setSession(tunnel.name).setMtu(tunnel.mtu ?: 1280).setConfigureIntent(open)
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        for (a in tunnel.address.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
            val (ip, prefix) = cidr(a)
            b.addAddress(ip, prefix)
        }
        if (routing != null) {
            // Applications ask the engine's resolver, which knows which names go where.
            b.addDnsServer(VIRTUAL_DNS)
            for (n in routing.add) b.addRoute(n.address, n.bits)
            if (NATIVE_EXCLUDE) for (n in routing.exclude) b.excludeRoute(IpPrefix(InetAddress.getByName(n.address), n.bits))
        } else {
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
        }
        // The builder takes a package it cannot resolve without a word, so the install check is ours: the name of a set
        // travels between phones, and one that never matches here is worth a line in the journal.
        val declared = when (apps) {
            AppRouting.None -> emptySet()
            is AppRouting.Disallow -> apps.packages
            is AppRouting.Allow -> apps.packages
        }
        val known = declared.filter { runCatching { packageManager.getApplicationInfo(it, 0) }.isSuccess }.toSet()
        val missing = declared - known
        when (apps) {
            AppRouting.None -> {}
            is AppRouting.Disallow -> for (pkg in known) runCatching { b.addDisallowedApplication(pkg) }
            is AppRouting.Allow -> {
                // An empty list would let every application in: with none of the chosen ones installed, none goes through.
                if (known.isEmpty()) b.addAllowedApplication(packageName) else for (pkg in known) runCatching { b.addAllowedApplication(pkg) }
            }
        }
        noteMissingPackages(missing.sorted())
        return b
    }

    /**
     * One line about the packages the rules name but this phone does not have. Written only when the list changed since
     * the last build of the interface: a reconnect, a network change or a route rebuild on the same rules stay silent.
     */
    private fun noteMissingPackages(missing: List<String>) {
        if (missing == graph.missingPackages) return
        graph.missingPackages = missing
        if (missing.isEmpty()) return
        val shown = missing.take(MISSING_SHOWN)
        val rest = if (missing.size > shown.size) " и ещё ${missing.size - shown.size}" else ""
        graph.log.info(
            "В наборе ${plural(missing.size, "приложение", "приложения", "приложений")} не установлено: " +
                "${shown.joinToString(", ")}$rest",
        )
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

        /** The engine routed another address: a new interface with the routes it states, whose descriptor it takes over. */
        override fun rebuild(routes: String): Int {
            val s = session ?: return -1
            return try {
                val pfd = configure(s.tunnel, s.apps, builderRoutes(parseRouteSpec(routes), NATIVE_EXCLUDE)).establish() ?: return -1
                val fd = pfd.detachFd()
                setUnderlyingNetworks(lastNetwork?.let { arrayOf(it) })
                fd
            } catch (e: Exception) {
                graph.log.warn(logMessage(ErrorCode.RTE_17, "не удалось перестроить интерфейс: ${e.message}"))
                -1
            }
        }
    }

    /**
     * The physical network changed: when it comes back, the keys are asked for their settings again (the server may
     * have changed them while there was nothing to hear it with); then the system is told which network the tunnel
     * rides on, and the engine's sockets are reopened.
     */
    private fun onNetworkChanged() {
        val available = graph.network.available.value
        val returned = available && !hadNetwork
        hadNetwork = available
        if (returned) graph.sen.pollNow("network")

        val running = engine ?: return
        val best = graph.network.best()
        if (best == lastNetwork) return
        lastNetwork = best
        setUnderlyingNetworks(best?.let { arrayOf(it) })
        rebindJob?.cancel()
        rebindJob = graph.scope.launch {
            delay(500) // one change of network is several callbacks
            try {
                // The names that go around the VPN are asked of the new network's resolvers.
                running.setDirectDns(graph.network.dnsServers().joinToString(","))
                // Keeps traffic moving on the new network while the reconnect below gets ready.
                withContext(Dispatchers.IO) { running.rebind() }
            } catch (e: CancellationException) {
                throw e // a newer change of network took over
            } catch (e: Exception) {
                graph.log.warn("Не удалось переоткрыть соединение после смены сети: ${e.message}")
            }
            // With no network there is nothing to reconnect over yet: the next one to come calls this again.
            if (best != null && engine === running) graph.manager.networkChanged()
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
