package org.maeneko.senawg.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.maeneko.senawg.Graph
import org.maeneko.senawg.ImportResult
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.asAppError
import org.maeneko.senawg.core.errors.failureLine
import org.maeneko.senawg.core.errors.reported
import org.maeneko.senawg.core.log.LogEntry
import org.maeneko.senawg.core.ma7.AppNotice
import org.maeneko.senawg.core.ma7.AppView
import org.maeneko.senawg.core.ma7.NoticeAction
import org.maeneko.senawg.core.ma7.Priority
import org.maeneko.senawg.core.ma7.Tone
import org.maeneko.senawg.core.update.UpdateState
import org.maeneko.senawg.core.ma7.toAppNotices
import org.maeneko.senawg.core.sen.SubscriptionStatus
import org.maeneko.senawg.core.settings.MAX_DISMISSED
import kotlinx.coroutines.flow.map
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.androidRoutingKey
import org.maeneko.senawg.data.StoreHealth
import org.maeneko.senawg.data.ProfileResult
import org.maeneko.senawg.data.RoutingProfile
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.core.sen.CachedDevices
import org.maeneko.senawg.core.sen.SenState
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.resolveDns
import org.maeneko.senawg.core.wallpaper.WallpaperState
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.core.tunnel.AUTO_RECONNECT_EVERY_MS
import org.maeneko.senawg.core.tunnel.AutoReconnect
import org.maeneko.senawg.vpn.measurePing

/** A quick return to the app (a dialog, the system's own screen) must not cost the keys' servers a request. */
private const val KEY_RESUME_DEBOUNCE_MS = 2_500L

/** A reconnect asked while the tunnel is busy is looked at again once the operation under way has had time to finish. */
private const val AUTO_RECONNECT_BUSY_MS = 2_500L

/** How an automatic reconnect ended: what the series does next. */
private enum class AutoOutcome { Done, Busy, NotRunning, Failed }

/** What the ping button shows, from «never measured» to a number. */
data class PingModel(
    /** null with [measured]: nothing answered. */
    val ms: Int? = null,
    val measured: Boolean = false,
    val busy: Boolean = false,
) {
    val text: String? get() = if (busy) "…" else if (!measured) null else ms?.let { "$it мс" } ?: "нет ответа"
}

class AppViewModel(private val graph: Graph) : ViewModel() {
    val state: StateFlow<AppState> = graph.manager.state
    val settings: StateFlow<UiSettings> = graph.settings.flow
    val logs: StateFlow<List<LogEntry>> = graph.log.entries

    /** The wallpaper: the picture and how it sits behind the interface. */
    val wallpaper: StateFlow<WallpaperState> = graph.wallpapers.flow
    fun updateWallpaper(change: (WallpaperState) -> WallpaperState) = graph.wallpapers.update(change)
    suspend fun importWallpaper(uri: Uri): Boolean = graph.wallpapers.importUri(uri)
    fun clearWallpaper() = graph.wallpapers.clearImage()

    /** The master keys (sen://): their state for the «Ключ» screen and the groups of the server list. */
    val keys: StateFlow<SenState> = graph.sen.state

    /** Files that did not read: the key, above all — the tab is hidden without it, and silence looks like a loss. */
    val storeProblems = StoreHealth.problems

    /** What the main screen shows: the keys the server revoked and what MA7 says to each account, minus what was closed; the subscription first. */
    val notices: StateFlow<List<AppNotice>> = combine(graph.sen.state, graph.ma7Notices.notices, graph.settings.flow) { sen, ma7, s ->
        val revoked = sen.revoked.map {
            AppNotice(
                id = "sen-revoked-${it.id}", tone = Tone.ERROR, priority = Priority.HIGH,
                title = "Мастер-ключ «${it.name}» отозван",
                text = if (sen.accounts.isNotEmpty()) "Его серверы убраны с телефона. Если подписка оплачена, получите новый ключ в Telegram-боте MA7."
                else "Его серверы убраны с телефона. Чтобы снова подключиться, нужен новый ключ.",
                action = if (sen.accounts.isNotEmpty()) NoticeAction("Профиль", AppView.PROFILE) else null, at = it.at,
            )
        }
        val own = toAppNotices(ma7.filterKeys { it in sen.accounts })
        // A new version is not here: the capsule over the server bar says it.
        (revoked + own).filter { it.id !in s.dismissedNotices }
            .sortedWith(compareBy<AppNotice> { it.priority.ordinal }.thenByDescending { it.at })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The «Обновления» card. The work goes on the app's own scope: leaving the screen does not stop a download. */
    val update: StateFlow<UpdateState> = graph.updates.state
    fun checkUpdate() { graph.scope.launch { graph.checkUpdates() } }
    fun downloadUpdate() { graph.scope.launch { graph.updates.download() } }
    fun pauseUpdate() = graph.updates.pause()
    fun installUpdate() { graph.scope.launch { graph.updates.install() } }

    fun dismissNotice(id: String) {
        if (notices.value.any { it.id == id && it.dismissible }) graph.settings.update { it.copy(dismissedNotices = (it.dismissedNotices + id).takeLast(MAX_DISMISSED)) }
    }

    /** The app came to the front: MA7's notices are looked at again, unless that was done a moment ago. */
    fun poke() = graph.ma7Notices.poke()

    private var keysOnResumeJob: Job? = null

    /**
     * The app came to the front: the keys' settings are renewed too. A return a couple of seconds later (a system
     * dialog, a permission screen) restarts the wait instead of costing the server a request.
     */
    fun keysOnResume() {
        keysOnResumeJob?.cancel()
        keysOnResumeJob = viewModelScope.launch {
            delay(KEY_RESUME_DEBOUNCE_MS)
            graph.sen.pollNow("resume")
        }
    }

    /** The MA7 accounts for «Профиль», and the ones whose key is gone from this phone. */
    val accounts: StateFlow<List<String>> = graph.sen.state.map { it.accounts }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val keyless: StateFlow<List<String>> = graph.sen.state.map { sen -> sen.accounts.filter { a -> sen.subscriptions.none { it.login == a && it.status != SubscriptionStatus.REVOKED } } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val profile = ProfileApi(graph)

    fun cachedDevices(id: String): CachedDevices? = graph.devices.get(id)

    /** Asks the key's server for its devices; the last answer stands in until the next one comes, and outlives the app. */
    suspend fun loadDevices(id: String): CachedDevices = reporting {
        CachedDevices(graph.sen.devices(id), System.currentTimeMillis()).also { graph.devices.put(id, it) }
    }
    suspend fun refreshKey(id: String) { reporting { graph.sen.refresh(id) } }
    suspend fun unbindKey(id: String) { reporting { graph.sen.removeSubscription(id); graph.devices.remove(id) } }

    private val _ping = MutableStateFlow(PingModel())
    val ping: StateFlow<PingModel> = _ping.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Short messages for a snackbar: what an action could not do. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _pendingOpen = MutableStateFlow<String?>(null)

    /** The section a tapped notification asked for; [AppRoot] takes it and clears it. */
    val pendingOpen: StateFlow<String?> = _pendingOpen.asStateFlow()

    fun requestOpen(target: String) {
        _pendingOpen.value = target
    }

    fun consumeOpen() {
        _pendingOpen.value = null
    }

    /** The server the power button acts on: the running one, else the last picked, else the first. */
    fun current(state: AppState, settings: UiSettings): Tunnel? =
        state.tunnels.find { it.id == state.activeId }
            ?: state.tunnels.find { it.id == settings.lastTunnelId }
            ?: state.tunnels.firstOrNull()

    fun connect(id: String) = run { graph.connect(id); _ping.value = PingModel() }
    fun disconnect() = run { graph.disconnect(); _ping.value = PingModel() }

    /** A row of the server list: with nothing running it only picks the server, with a tunnel up it switches to it. */
    fun pick(id: String) {
        if (state.value.activeId != null) connect(id) else graph.settings.update { it.copy(lastTunnelId = id) }
    }

    fun remove(id: String) = run { graph.removeTunnel(id) }

    suspend fun import(text: String, name: String? = null): ImportResult = graph.importLink(text, name).also {
        if (it is ImportResult.Ok) graph.settings.update { s -> s.copy(lastTunnelId = it.tunnel.id) }
    }

    suspend fun peek(link: String): KeyBindings? = graph.peekKey(link)

    fun checkPing() {
        val s = state.value
        val active = s.tunnels.find { it.id == s.activeId } ?: return
        if (_ping.value.busy) return
        _ping.value = PingModel(busy = true)
        viewModelScope.launch {
            val ms = measurePing(resolveDns(active.dns, settings.value))
            _ping.value = PingModel(ms = ms, measured = true)
        }
    }

    /**
     * `settings.json` holds routing this build could not read: it stays in the file untouched and acts as «Всё через
     * VPN» until the person saves new rules. The screens say so rather than showing empty lists as if they were empty.
     */
    val routingUnread: StateFlow<Boolean> = graph.settings.routingUnread

    /** The saved sets of routing rules: what «Конфигурация» lists, and which of them is in force. */
    val routingProfiles: StateFlow<List<RoutingProfile>> = graph.routingProfiles.flow

    /** The draft of «Конфигурация»'s JSON editor, its open form and questions: it outlives a turn of the phone. */
    val routingConfig = RoutingConfigState()

    /**
     * A change of the rules by hand (a list, the advanced editor). When the store takes it, the set the rules came from
     * stops being their source and the chip goes back to the summary; an edit it refuses (a line still being typed)
     * leaves both the rules and the set as they were.
     */
    fun updateRouting(change: (RoutingSettings) -> RoutingSettings) {
        applyManualRouting(graph.settings, graph.routingProfiles, change)
    }

    /** The rules put in force: a set's own snapshot, or the JSON the person applied. A running tunnel reconnects. */
    fun applyRouting(routing: RoutingSettings, setName: String? = null) {
        // The tunnel was built from the rules in force: nothing may replace them under it, even if a screen is missed.
        if (tunnelLocked.value) {
            graph.log.warn("Правила не меняются, пока VPN включён")
            return
        }
        graph.settings.update { it.copy(routing = routing, activeRoutingSet = setName) }
        // The store keeps the previous rules when a line does not parse: no set may claim rules that are not in force.
        if (!inForce(routing)) {
            graph.settings.update { it.copy(activeRoutingSet = null) }
            if (graph.routingProfiles.active() != null) graph.routingProfiles.setActive(null)
            return
        }
        if (graph.routingProfiles.active() != setName) graph.routingProfiles.setActive(setName)
        if (state.value.activeId != null) reconnect()
    }

    fun applyRoutingSet(profile: RoutingProfile) = applyRouting(profile.routing, profile.name)

    /**
     * «По умолчанию» tapped: the rules in force stop coming from a set. Only the set's name goes — the rules stay
     * exactly as they are and the tunnel keeps running on them, so there is no reconnect. A tap on an already active
     * row writes nothing, and under a live VPN the row is read-only like the others.
     */
    fun applyDefaultRouting() {
        val locked = tunnelLocked.value
        if (!clearActiveRoutingSet(graph.settings, graph.routingProfiles, locked) && locked) {
            graph.log.warn("Правила не меняются, пока VPN включён")
        }
    }

    private fun inForce(routing: RoutingSettings): Boolean =
        androidRoutingKey(settings.value.routing) == androidRoutingKey(routing)

    /** A set written: the active one is applied in the same step, as the desktop's does; a rename follows the name. */
    fun saveRoutingSet(original: String?, name: String, routing: RoutingSettings): ProfileResult {
        if (tunnelLocked.value) {
            graph.log.warn("Правила не меняются, пока VPN включён")
            return ProfileResult.Err("Отключите VPN, чтобы менять правила")
        }
        val result = if (original == null) graph.routingProfiles.save(name, routing) else graph.routingProfiles.replace(original, name, routing)
        if (result !is ProfileResult.Ok) return result
        val active = graph.routingProfiles.active()
        val nowActive = active != null && active.equals(name.trim(), ignoreCase = true)
        if (!nowActive) {
            graph.settings.update { it.copy(activeRoutingSet = active) }
            return result
        }
        graph.settings.update { it.copy(routing = routing, activeRoutingSet = active) }
        if (!inForce(routing)) {
            // The rules were refused as a whole: the set is saved, but it is not what is acting now.
            graph.settings.update { it.copy(activeRoutingSet = null) }
            if (graph.routingProfiles.active() != null) graph.routingProfiles.setActive(null)
            return result
        }
        if (state.value.activeId != null) reconnect()
        return result
    }

    /** A set removed: the rules in force stay as they are, they just have no set to come from any more. */
    fun deleteRoutingSet(name: String): ProfileResult {
        val result = graph.routingProfiles.delete(name)
        if (result is ProfileResult.Ok) graph.settings.update { s ->
            if (s.activeRoutingSet.equals(name, ignoreCase = true)) s.copy(activeRoutingSet = null) else s
        }
        return result
    }

    /** The routing the running tunnel was started with differs from the settings: it shows on the next connection. */
    val routingStale: StateFlow<Boolean> = combine(graph.appliedRouting, graph.settings.flow) { applied, s ->
        applied != null && applied != androidRoutingKey(s.routing)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * The VPN is up, so the rules are frozen: the screen is read-only and an apply is refused. The service counts as
     * well as the manager's active tunnel — it is up a moment earlier, and that moment is enough to edit the rules.
     */
    val tunnelLocked: StateFlow<Boolean> = combine(state, graph.vpnRunning) { s, up -> routingLocked(s.activeId, up) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, routingLocked(state.value.activeId, graph.vpnRunning.value))

    private val autoReconnect = AutoReconnect()
    private var autoReconnectJob: Job? = null
    private val _autoReconnecting = MutableStateFlow(false)

    /**
     * The stale-routing notice says the app is reconnecting itself while that is under way or still has tries left, and
     * offers the person the button only once it has given up.
     */
    val autoReconnecting: StateFlow<Boolean> = _autoReconnecting.asStateFlow()

    init {
        // The rules changed under a running tunnel, or a tunnel came up on rules that no longer match: bring it up again on
        // its own, as the desktop does. A manual reconnect or rules back in force start the allowance over.
        viewModelScope.launch {
            combine(routingStale, state) { stale, s -> stale && s.activeId != null }
                .distinctUntilChanged()
                .collect { needed ->
                    if (needed) {
                        autoReconnectNow()
                    } else if (!routingStale.value) {
                        // The rules are in force again (an automatic attempt or a manual reconnect): the row starts over.
                        autoReconnect.reset()
                        _autoReconnecting.value = false
                    }
                }
        }
    }

    /** Starts the automatic series unless one is running already: one change of rules must not stack two reconnects. */
    private fun autoReconnectNow() {
        if (autoReconnectJob?.isActive == true) return
        autoReconnectJob = viewModelScope.launch {
            _autoReconnecting.value = true
            var more = false
            try {
                more = autoReconnectSeries()
            } finally {
                _autoReconnecting.value = more && routingStale.value && state.value.activeId != null
            }
        }
    }

    /**
     * Tries until the rules are in force, the tunnel is gone or the allowance is spent. A tunnel busy with something the
     * person started gets one more look right after it finishes; anything else waits out the minute.
     */
    private suspend fun autoReconnectSeries(): Boolean {
        var busyRetried = false
        var skipThrottle = false
        while (routingStale.value && state.value.activeId != null) {
            if (!skipThrottle) {
                val wait = autoReconnect.waitMs(now()) ?: return false
                if (wait > 0) {
                    delay(wait)
                    continue
                }
            }
            skipThrottle = false
            autoReconnect.noteAttempt(now())
            when (autoReconnectOnce()) {
                AutoOutcome.Done -> Unit
                AutoOutcome.NotRunning -> return false
                AutoOutcome.Busy -> {
                    // One look more at the end of the operation under way: the rules may be in force by then, and a second
                    // busy answer means the person is working on the tunnel themselves.
                    if (busyRetried) return false
                    busyRetried = true
                    delay(AUTO_RECONNECT_BUSY_MS)
                    if (!routingStale.value) return false
                    if (!autoReconnect.hasBudget(now())) return false
                    skipThrottle = true
                    continue
                }
                AutoOutcome.Failed -> Unit
            }
            if (!routingStale.value || state.value.activeId == null) return false
            if (!autoReconnect.hasBudget(now())) return false
            delay(AUTO_RECONNECT_EVERY_MS)
        }
        return false
    }

    /** One reconnect, with its failure kept out of the caller: the journal takes it and the notice stays. */
    private suspend fun autoReconnectOnce(): AutoOutcome = try {
        graph.manager.reconnect()
        AutoOutcome.Done
    } catch (e: CancellationException) {
        throw e
    } catch (e: AppError) {
        when (e.code) {
            // Nothing was tried: the tunnel is busy with an operation of the person's own.
            ErrorCode.TUN_04 -> AutoOutcome.Busy
            // The tunnel is not up any more: there is nothing to bring up, and no notice is shown without one.
            ErrorCode.TUN_06 -> AutoOutcome.NotRunning
            else -> { graph.log.warn(failureLine(e)); AutoOutcome.Failed }
        }
    } catch (e: Exception) {
        graph.log.warn(failureLine(e))
        AutoOutcome.Failed
    }

    private fun now() = System.currentTimeMillis()

    fun strictPrivateDns() = graph.network.strictPrivateDns()
    fun reconnect() {
        // A reconnect by hand starts the automatic series over: the person's own wish is no reason to hold back later.
        autoReconnect.reset()
        _autoReconnecting.value = false
        run { graph.manager.reconnect() }
    }

    fun update(change: (UiSettings) -> UiSettings) = graph.settings.update(change)
    fun clearLogs() = graph.log.clear()

    /** What a screen asks for directly: a failure goes to the journal with its details, and on as «КОД: текст». */
    private suspend fun <T> reporting(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw e.asAppError().also { graph.log.error(failureLine(it)) }
    }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                _messages.tryEmit(e.reported(graph.log))
            }
        }
    }
}
