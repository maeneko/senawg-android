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
import kotlinx.coroutines.launch
import org.maeneko.senawg.Graph
import org.maeneko.senawg.ImportResult
import org.maeneko.senawg.core.config.Tunnel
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
import org.maeneko.senawg.data.ProfileResult
import org.maeneko.senawg.data.RoutingProfile
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.core.sen.CachedDevices
import org.maeneko.senawg.core.sen.SenState
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.resolveDns
import org.maeneko.senawg.core.wallpaper.WallpaperState
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.vpn.measurePing

/** A quick return to the app (a dialog, the system's own screen) must not cost the keys' servers a request. */
private const val KEY_RESUME_DEBOUNCE_MS = 2_500L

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

    private fun inForce(routing: RoutingSettings): Boolean =
        androidRoutingKey(settings.value.routing) == androidRoutingKey(routing)

    /** A set written: the active one is applied in the same step, as the desktop's does; a rename follows the name. */
    fun saveRoutingSet(original: String?, name: String, routing: RoutingSettings): ProfileResult {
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

    fun strictPrivateDns() = graph.network.strictPrivateDns()
    fun reconnect() = run { graph.manager.reconnect() }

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
