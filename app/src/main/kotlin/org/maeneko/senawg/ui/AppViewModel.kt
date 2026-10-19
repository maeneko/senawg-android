package org.maeneko.senawg.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import org.maeneko.senawg.core.log.LogEntry
import org.maeneko.senawg.core.routing.routingKey
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.core.sen.KeyDevices
import org.maeneko.senawg.core.sen.SenState
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.resolveDns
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

/** A notification over the main screen. */
data class AppNotice(val id: String, val title: String, val text: String)

class AppViewModel(private val graph: Graph) : ViewModel() {
    val state: StateFlow<AppState> = graph.manager.state
    val settings: StateFlow<UiSettings> = graph.settings.flow
    val logs: StateFlow<List<LogEntry>> = graph.log.entries

    /** The master keys (sen://): their state for the «Ключ» screen and the groups of the server list. */
    val keys: StateFlow<SenState> = graph.sen.state

    private val dismissed = MutableStateFlow(emptySet<String>())

    /** The keys the server revoked since the start (the key itself is gone by then), newest first, until closed. */
    val notices: StateFlow<List<AppNotice>> = combine(graph.sen.state, dismissed) { sen, closed ->
        sen.revoked.sortedByDescending { it.at }.map {
            AppNotice(
                id = "sen-revoked-${it.id}",
                title = "Мастер-ключ «${it.name}» отозван",
                text = if (sen.accounts.isNotEmpty()) "Его серверы убраны с телефона. Если подписка оплачена, получите новый ключ в Telegram-боте MA7."
                else "Его серверы убраны с телефона. Чтобы снова подключиться, нужен новый ключ.",
            )
        }.filter { it.id !in closed }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun dismissNotice(id: String) { dismissed.value += id }

    private val devicesCache = HashMap<String, KeyDevices>()
    fun cachedDevices(id: String): KeyDevices? = devicesCache[id]

    /** Asks the key's server for its devices; the last answer stands in until the next one comes. */
    suspend fun loadDevices(id: String): KeyDevices = graph.sen.devices(id).also { devicesCache[id] = it }
    suspend fun refreshKey(id: String) { graph.sen.refresh(id) }
    suspend fun unbindKey(id: String) { graph.sen.removeSubscription(id); devicesCache.remove(id) }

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

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                _messages.tryEmit(e.message ?: e.toString())
            }
        }
    }
}
