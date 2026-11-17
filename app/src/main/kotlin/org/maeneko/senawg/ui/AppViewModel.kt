package org.maeneko.senawg.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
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
import org.maeneko.senawg.core.routing.routingKey
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.core.sen.CachedDevices
import org.maeneko.senawg.core.sen.SenState
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.resolveDns
import org.maeneko.senawg.core.wallpaper.WallpaperState
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.vpn.measurePing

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

    /** The routing the running tunnel was started with differs from the settings: it shows on the next connection. */
    val routingStale: StateFlow<Boolean> = combine(graph.appliedRouting, graph.settings.flow) { applied, s ->
        applied != null && applied != routingKey(s.routing)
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
