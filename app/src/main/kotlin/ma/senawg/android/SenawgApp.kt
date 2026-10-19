package ma.senawg.android

import android.app.Application
import android.net.VpnService
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ma.senawg.android.core.config.Tunnel
import ma.senawg.android.core.config.VpnLinkError
import ma.senawg.android.core.config.detectAwgVersion
import ma.senawg.android.core.config.parseVpnLink
import ma.senawg.android.core.log.LogStore
import ma.senawg.android.core.settings.resolveDns
import ma.senawg.android.core.tunnel.TunnelManager
import ma.senawg.android.data.KeystoreCipher
import ma.senawg.android.data.SecretStore
import ma.senawg.android.data.SettingsStore
import ma.senawg.android.data.TunnelStore
import ma.senawg.android.vpn.EngineLog
import ma.senawg.android.vpn.NetworkMonitor
import ma.senawg.android.vpn.ServiceBackend
import ma.senawg.android.vpn.probeTunnel

sealed interface ImportResult {
    data class Ok(val tunnel: Tunnel) : ImportResult
    data class Failed(val error: String) : ImportResult
}

class SenawgApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
    }
}

/** The app's long-lived objects: they outlive the screen, because the tunnel does. */
class Graph(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val log = LogStore()
    val engineLog = EngineLog(log)
    val settings = SettingsStore(app.filesDir)
    private val secrets = SecretStore(File(app.filesDir, "secrets.bin"), KeystoreCipher())
    val tunnels = TunnelStore(app.filesDir, secrets)
    val network = NetworkMonitor(app).also { it.start() }
    private val backend = ServiceBackend(app, network)

    val manager: TunnelManager = TunnelManager(
        scope = scope,
        backend = backend,
        repo = tunnels,
        log = log,
        probe = { stats ->
            val s = manager.state.value
            val active = s.tunnels.find { it.id == s.activeId }
            probeTunnel(stats, active?.allowedIps.orEmpty(), active?.let { resolveDns(it.dns, settings.current()).firstOrNull() })
        },
        settings = settings::current,
    )

    fun importLink(link: String, name: String? = null): ImportResult = try {
        val parsed = parseVpnLink(link, name)
        val tunnel = tunnels.add(parsed)
        log.info("Добавлен сервер «${tunnel.name}» (${tunnel.endpoint}, ${detectAwgVersion(tunnel.awg).label})")
        manager.refresh()
        ImportResult.Ok(tunnel)
    } catch (e: VpnLinkError) {
        ImportResult.Failed(e.message ?: "Не удалось разобрать ссылку")
    } catch (e: Exception) {
        ImportResult.Failed(e.message ?: "Не удалось сохранить туннель")
    }

    suspend fun connect(id: String) {
        settings.update { it.copy(lastTunnelId = id) }
        manager.connect(id)
    }

    suspend fun disconnect() {
        manager.state.value.activeId?.let { manager.disconnect(it) }
    }

    /** Always-on VPN and the quick tile: the last server used, without a screen to ask on. */
    suspend fun connectLast() {
        if (manager.state.value.activeId != null) return
        val id = settings.current().lastTunnelId?.takeIf { wanted -> tunnels.tunnels().any { it.id == wanted } }
            ?: tunnels.tunnels().firstOrNull()?.id
            ?: return
        runCatching { manager.connect(id) }.onFailure { log.warn("Не удалось подключиться автоматически: ${it.message}") }
    }

    fun removeTunnel(id: String) {
        check(!manager.isActive(id)) { "Сначала отключите туннель" }
        val name = tunnels.tunnels().find { it.id == id }?.name
        tunnels.remove(id)
        log.info("Удалён сервер «${name ?: id}»")
        manager.forget(id)
    }
}
