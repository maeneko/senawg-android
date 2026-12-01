package org.maeneko.senawg

import android.app.Application
import android.app.NotificationManager
import android.os.Build
import android.provider.Settings
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.toHex
import org.maeneko.senawg.core.config.detectAwgVersion
import org.maeneko.senawg.core.config.parseImport
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.reported
import org.maeneko.senawg.core.log.LogStore
import org.maeneko.senawg.core.settings.resolveDns
import org.maeneko.senawg.core.ma7.Ma7Accounts
import org.maeneko.senawg.core.ma7.Ma7Client
import org.maeneko.senawg.core.ma7.Ma7Notices
import org.maeneko.senawg.core.ma7.Ma7NoticesHost
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.core.sen.MasterKeyPreview
import org.maeneko.senawg.core.sen.SenClient
import org.maeneko.senawg.core.sen.SenHost
import org.maeneko.senawg.core.sen.SenManager
import org.maeneko.senawg.core.sen.TunnelControl
import org.maeneko.senawg.core.sen.isSenLink
import org.maeneko.senawg.core.sen.sha256
import org.maeneko.senawg.core.tunnel.TunnelHooks
import org.maeneko.senawg.core.tunnel.TunnelManager
import org.maeneko.senawg.core.update.Found
import org.maeneko.senawg.core.update.UpdateHost
import org.maeneko.senawg.core.update.UpdateSource
import org.maeneko.senawg.core.update.Updater
import org.maeneko.senawg.data.DevicesFileStore
import org.maeneko.senawg.vpn.AwgVpnService
import org.maeneko.senawg.data.FileSubscriptionStore
import org.maeneko.senawg.data.KeystoreCipher
import org.maeneko.senawg.data.Ma7FileStore
import org.maeneko.senawg.data.RoutingProfilesStore
import org.maeneko.senawg.data.seedRoutingPresets
import org.maeneko.senawg.vpn.HttpMa7Transport
import org.maeneko.senawg.data.SecretStore
import org.maeneko.senawg.data.SettingsStore
import org.maeneko.senawg.data.TunnelStore
import org.maeneko.senawg.data.WallpaperStore
import org.maeneko.senawg.notify.ensureAccountChannel
import org.maeneko.senawg.vpn.ApkInstaller
import org.maeneko.senawg.vpn.EngineCrypto
import org.maeneko.senawg.vpn.EngineLog
import org.maeneko.senawg.vpn.HttpSenTransport
import org.maeneko.senawg.vpn.HttpUpdateTransport
import org.maeneko.senawg.vpn.NetworkMonitor
import org.maeneko.senawg.vpn.ServiceBackend
import org.maeneko.senawg.vpn.probeTunnel

/** The first look at the site a little after the app starts (not in the way of the start), then every six hours while the process lives. */
private const val UPDATE_FIRST_MS = 20_000L
private const val UPDATE_EVERY_MS = 6 * 3600_000L

sealed interface ImportResult {
    /** [bindings]: only for a master key, and only when its server could say how many device slots are taken. */
    data class Ok(val tunnel: Tunnel, val bindings: KeyBindings? = null) : ImportResult
    data class Failed(val error: String) : ImportResult
}

class SenawgApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
        // The account channel is made once; a notice posted to a channel that never existed is dropped by the system.
        ensureAccountChannel(this)
    }
}

/** The app's long-lived objects: they outlive the screen, because the tunnel does. */
class Graph(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val log = LogStore()
    val engineLog = EngineLog(log)
    val settings = SettingsStore(app.filesDir, log)
    /** The named sets of routing rules («Домашний», «Работа»): a file of their own next to settings.json. */
    val routingProfiles = RoutingProfilesStore(app.filesDir)
    init {
        // «Россия» and the other sets that ship with the build: added once, never put in force.
        seedRoutingPresets(
            routingProfiles,
            read = { path -> runCatching { app.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull() },
            revisions = { settings.current().routingPresetRevisions },
            remember = { name, revision -> settings.update { it.copy(routingPresetRevisions = it.routingPresetRevisions + (name to revision)) } },
            log = { log.warn(it) },
        )
    }
    /** The wallpaper (picture + its blur/dim/fade/…): a store of its own, as on the desktop, not part of settings.json. */
    val wallpapers = WallpaperStore(app)
    private val secrets = SecretStore(File(app.filesDir, "secrets.bin"), KeystoreCipher())
    val tunnels = TunnelStore(app.filesDir, secrets)
    val network = NetworkMonitor(app).also { it.start() }

    /** The routing key the running tunnel was started with; null with nothing running. A different key in the settings needs a reconnect. */
    val appliedRouting = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /**
     * The packages a routing set names that are not installed, as last written to the journal. A set travels between
     * phones, so a name that never matches here is worth one line — and a reconnect on the same rules is not news.
     */
    @Volatile var missingPackages: List<String> = emptyList()

    /**
     * The VPN service while it is up. The manager's `activeId` names the tunnel a moment later, so the routing screen
     * asks this as well: the rules must not be edited in that moment.
     */
    val vpnRunning: StateFlow<Boolean> = AwgVpnService.instance.map { it != null }
        .stateIn(scope, SharingStarted.Eagerly, AwgVpnService.instance.value != null)
    private val backend = ServiceBackend(app, network)
    private val subscriptions = FileSubscriptionStore(app.filesDir) { log.warn(it) }

    /** What the manifest says; the update check compares against it. */
    val appVersion: String = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "0"

    private val ma7Client = Ma7Client(HttpMa7Transport())

    /** The MA7 accounts' profiles (cached) and their payment requests. */
    val accounts = Ma7Accounts(ma7Client, Ma7FileStore(app.filesDir), scope)

    /** The master keys' device lists, as last fetched. */
    val devices = DevicesFileStore(app.filesDir)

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
        hooks = TunnelHooks(beforeConnect = { sen.beforeConnect(it) }, onStale = { sen.onStale(it) }),
    )

    /** The master keys (sen://). Their requests leave by the physical network, around the tunnel. */
    val sen: SenManager = SenManager(
        scope,
        SenHost(
            request = SenClient(HttpSenTransport { network.best() }, EngineCrypto)::request,
            crypto = EngineCrypto,
            subs = subscriptions,
            tunnels = tunnels,
            secrets = secrets,
            control = object : TunnelControl {
                override fun isActive(id: String) = manager.isActive(id)
                override suspend fun connect(id: String) = manager.connect(id)
                override suspend fun disconnect(id: String) {
                    manager.disconnect(id)
                    settings.update { it.copy(wantedUp = false) }
                }
                override suspend fun reconnect() = manager.reconnect()
                override fun forget(id: String) = manager.forget(id)
            },
            log = log,
            version = appVersion,
            deviceId = { signPub -> deviceId(app, signPub) },
            deviceName = { Build.MODEL.trim().take(64).ifEmpty { "Android" } },
        ),
    ).also { it.start() }

    /** What MA7's notice center says to each account. */
    val ma7Notices = Ma7Notices(
        scope,
        object : Ma7NoticesHost {
            override fun accounts() = sen.state.value.accounts
            override suspend fun fetch(login: String) = ma7Client.notices(login)
            override fun dismissed() = settings.current().dismissedNotices
            override fun forget(ids: List<String>) = settings.update { s -> s.copy(dismissedNotices = s.dismissedNotices.filter { it !in ids }) }
            override fun log(message: String) = this@Graph.log.warn(message)
        },
    )

    val ma7 get() = ma7Client

    private val updateFiles = File(app.cacheDir, "updates")
    internal val updateSource = UpdateSource(HttpUpdateTransport { network.best() }, EngineCrypto, appVersion, updateFiles, log = { log.info(it) })
    private val apkInstaller = ApkInstaller(app)

    /** A new version of the app: found on the site, downloaded and verified by our key, put over this one by the system's installer. */
    val updates = Updater(object : UpdateHost {
        override suspend fun check() = updateSource.check()
        override suspend fun download(found: Found, report: (Long, Long) -> Unit) = updateSource.download(found, report)
        override suspend fun install(version: String, file: File) = apkInstaller.install(file)
        // A download of a dozen megabytes by itself only where it costs nothing; on mobile data the person is asked.
        override fun downloadsByItself() = settings.current().autoUpdate && !network.metered()
        override fun log(level: String, message: String) = when (level) {
            "error" -> this@Graph.log.error(message)
            "warn" -> this@Graph.log.warn(message)
            else -> this@Graph.log.info(message)
        }
    })

    /** Asks the site for a new version unless that was done lately, or the person turned checking off. */
    suspend fun checkUpdatesIfDue() {
        val s = settings.current()
        if (!s.autoUpdate || System.currentTimeMillis() - s.updateCheckedAt < UPDATE_EVERY_MS) return
        settings.update { it.copy(updateCheckedAt = System.currentTimeMillis()) }
        updates.check()
    }

    /** «Проверить обновления»: at once, whatever the setting says. */
    suspend fun checkUpdates() {
        settings.update { it.copy(updateCheckedAt = System.currentTimeMillis()) }
        updates.check()
    }

    init {
        // A file left by the last update is of no use: the card starts from «Проверить обновления».
        updateFiles.deleteRecursively()
        ma7Notices.start()
        scope.launch {
            delay(UPDATE_FIRST_MS)
            while (true) {
                runCatching { checkUpdatesIfDue() }
                delay(UPDATE_EVERY_MS)
            }
        }
        // A downloaded update is told about only in SenAWG itself (the question on opening, the pill, the card in «Настройки»); the
        // notification channel older versions made for it goes, with any notice still in it.
        app.getSystemService(NotificationManager::class.java).deleteNotificationChannel("updates")
        // The tunnel list changes under a master key's refresh; the screens read it through the tunnel manager.
        scope.launch { sen.state.collect { manager.refresh() } }
        // The background job runs while there is a key to refresh or a tunnel the system may take down.
        scope.launch {
            combine(sen.state.map { it.subscriptions.isNotEmpty() }, settings.flow.map { it.wantedUp }) { keys, up -> keys || up }
                .distinctUntilChanged().collect { SenRefreshWorker.schedule(app, it) }
        }
    }

    suspend fun importLink(link: String, name: String? = null): ImportResult = try {
        if (isSenLink(link)) {
            val key = sen.import(link)
            manager.refresh()
            ImportResult.Ok(key.tunnel, key.bindings)
        } else {
            val parsed = parseImport(link, name)
            val tunnel = tunnels.add(parsed)
            log.info("Добавлен сервер «${tunnel.name}» (${tunnel.endpoint}, ${detectAwgVersion(tunnel.awg).label})")
            manager.refresh()
            ImportResult.Ok(tunnel)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ImportResult.Failed(e.reported(log, ErrorCode.STO_02))
    }

    /** How many slots of a pasted master key are taken; null for anything else, or when the server cannot say. */
    suspend fun peekKey(link: String): KeyBindings? = if (isSenLink(link)) sen.peek(link) else null

    /** What a pasted link is, before it is saved: a master key says only its name and address. */
    fun previewKey(link: String): MasterKeyPreview? = try {
        if (isSenLink(link)) sen.preview(link) else null
    } catch (_: Exception) {
        null
    }

    suspend fun connect(id: String) {
        settings.update { it.copy(lastTunnelId = id) }
        try {
            manager.connect(id)
        } catch (e: Exception) {
            settings.update { it.copy(wantedUp = false) }
            throw e
        }
        // From here, a process the system kills is brought back up by the service (AwgVpnService.restore).
        settings.update { it.copy(wantedUp = true) }
    }

    suspend fun disconnect() {
        settings.update { it.copy(wantedUp = false) }
        manager.state.value.activeId?.let { manager.disconnect(it) }
    }

    /** The system took the VPN away (another VPN, or the permission withdrawn): nothing to bring back. */
    fun revoked() = settings.update { it.copy(wantedUp = false) }

    /** Always-on VPN and the quick tile: the last server used, without a screen to ask on. */
    suspend fun connectLast() {
        if (manager.state.value.activeId != null) return
        val id = settings.current().lastTunnelId?.takeIf { wanted -> tunnels.tunnels().any { it.id == wanted } }
            ?: tunnels.tunnels().firstOrNull()?.id
            ?: return
        runCatching { connect(id) }.onFailure { log.warn("Не удалось подключиться автоматически: ${it.message}") }
    }

    suspend fun removeTunnel(id: String) {
        if (manager.isActive(id)) throw AppError(ErrorCode.TUN_03)
        val tunnel = tunnels.tunnels().find { it.id == id }
        // A card of a master key cannot be told apart from the key: the next refresh would bring it back.
        tunnel?.source?.let { return sen.removeSubscription(it.subId) }
        tunnels.remove(id)
        log.info("Удалён сервер «${tunnel?.name ?: id}»")
        manager.forget(id)
    }
}

/**
 * The id under which this phone registers with a master key. It survives a reinstall (ANDROID_ID stays with the
 * signing key), so the server takes a repeat for the same device instead of spending another slot, and it is hashed
 * with the key's own signing key, so it means nothing outside that one server.
 */
private fun deviceId(app: Application, signPub: ByteArray): String {
    val androidId = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)?.takeIf { it.isNotEmpty() && it != "9774d56d682e549c" }
    val base = androidId ?: File(app.filesDir, "device.id").let { f ->
        runCatching { f.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: UUID.randomUUID().toString().also { runCatching { f.writeText(it) } }
    }
    return sha256("senawg:$base:${signPub.toHex()}".toByteArray(Charsets.UTF_8)).toHex().take(32)
}
