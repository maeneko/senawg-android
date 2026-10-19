package org.maeneko.senawg.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.maeneko.senawg.MainActivity
import org.maeneko.senawg.SenawgApp
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.core.tunnel.TunnelStatus

/** The quick-settings tile: shows whether the VPN is up and switches it, to the last server used. */
class VpnTileService : TileService() {
    private val graph get() = (application as SenawgApp).graph
    private var watching: Job? = null

    override fun onStartListening() {
        watching = graph.scope.launch { graph.manager.state.collect(::render) }
    }

    override fun onStopListening() {
        watching?.cancel()
    }

    override fun onClick() {
        val state = graph.manager.state.value
        when {
            state.busy -> Unit
            state.activeId != null -> graph.scope.launch { runCatching { graph.disconnect() } }
            // The system's consent has to be asked on screen: open the app, which asks it.
            VpnService.prepare(this) != null || graph.tunnels.tunnels().isEmpty() -> openApp()
            else -> graph.scope.launch { graph.connectLast() }
        }
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun render(state: AppState) {
        val tile = qsTile ?: return
        val active = state.tunnels.find { it.id == state.activeId }
        val status = active?.let { state.states[it.id]?.status }
        tile.state = if (active != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "SenAWG"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                active == null -> "Выключено"
                status == TunnelStatus.UP -> active.name
                else -> "Подключение…"
            }
        }
        tile.updateTile()
    }
}
