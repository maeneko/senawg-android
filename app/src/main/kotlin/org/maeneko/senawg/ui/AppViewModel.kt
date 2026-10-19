package org.maeneko.senawg.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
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

class AppViewModel(private val graph: Graph) : ViewModel() {
    val state: StateFlow<AppState> = graph.manager.state
    val settings: StateFlow<UiSettings> = graph.settings.flow
    val logs: StateFlow<List<LogEntry>> = graph.log.entries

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

    fun remove(id: String) {
        try {
            graph.removeTunnel(id)
        } catch (e: Exception) {
            _messages.tryEmit(e.message ?: "Не удалось удалить")
        }
    }

    fun import(text: String, name: String? = null): ImportResult = graph.importLink(text, name).also {
        if (it is ImportResult.Ok) graph.settings.update { s -> s.copy(lastTunnelId = it.tunnel.id) }
    }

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
