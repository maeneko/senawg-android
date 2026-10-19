package org.maeneko.senawg.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import org.maeneko.senawg.ui.components.EmphasizedAccelerate
import org.maeneko.senawg.ui.components.EmphasizedDecelerate
import org.maeneko.senawg.ui.components.SenIconImage
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.format.formatBytes
import org.maeneko.senawg.core.format.formatUptime
import org.maeneko.senawg.core.settings.TrafficView
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.core.tunnel.TunnelState
import org.maeneko.senawg.core.tunnel.TunnelStatus
import org.maeneko.senawg.ui.PingModel
import org.maeneko.senawg.ui.components.Notice
import org.maeneko.senawg.ui.components.PowerRing
import org.maeneko.senawg.ui.components.RingState
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.components.ServerBar
import org.maeneko.senawg.ui.components.ServerSubline
import org.maeneko.senawg.ui.components.UsageLine
import org.maeneko.senawg.ui.theme.sen

private fun isOn(s: TunnelState) = s.status == TunnelStatus.UP || s.status == TunnelStatus.CONNECTING

/** Data used and connection age, in the form chosen in Настройки; null when there is nothing to show. */
fun usageItems(state: TunnelState, ui: UiSettings, nowMs: Long): List<String>? {
    val stats = state.stats.takeIf { state.status == TunnelStatus.UP } ?: return null
    if (ui.traffic == TrafficView.HIDDEN && state.since == null) return null
    val items = mutableListOf<String>()
    when (ui.traffic) {
        TrafficView.TOTAL -> items += "потрачено ${formatBytes(stats.rxBytes + stats.txBytes, ui.units)}"
        TrafficView.SPLIT -> { items += "↓ ${formatBytes(stats.rxBytes, ui.units)}"; items += "↑ ${formatBytes(stats.txBytes, ui.units)}" }
        TrafficView.HIDDEN -> Unit
    }
    state.since?.let { items += "подключено ${formatUptime(it, nowMs)}" }
    return items
}

/**
 * The main screen: the header, the ring in the middle, what is wrong above it, the current server under it. The server
 * list opens over the page like the desktop's: a card slides up above the bar, the page and the header dim under it,
 * the bar stays lit.
 */
@Composable
fun TunnelsScreen(
    tunnel: Tunnel,
    app: AppState,
    settings: UiSettings,
    ping: PingModel,
    nowMs: Long,
    onPower: () -> Unit,
    onOpenList: () -> Unit,
    onCloseList: () -> Unit,
    onPick: (String) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Tunnel) -> Unit,
    onPing: () -> Unit,
    listOpen: Boolean,
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val st = app.states[tunnel.id] ?: TunnelState(tunnel.id, TunnelStatus.DOWN)
    val on = isOn(st)
    val stopping = app.busy && st.status == TunnelStatus.UP
    val spinning = st.status == TunnelStatus.CONNECTING || stopping
    val text = when {
        stopping -> "Отключение…"
        st.status == TunnelStatus.CONNECTING -> if (app.switching) "Переключение…" else "Подключение…"
        on -> "Подключено"
        else -> "Подключиться"
    }
    // The scrim fades in over 280 ms and out over 200, the sheet's rhythm.
    val dim by animateFloatAsState(if (listOpen) 1f else 0f, tween(if (listOpen) 280 else 200, easing = LinearEasing), label = "dim")
    val scrim = MaterialTheme.sen.scrim.let { it.copy(alpha = it.alpha * dim) }
    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize()) {
                header()
                // The ring is centred in what is left under the header, as the desktop's hero is; a notice above it scrolls the page a little.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val room = maxHeight
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        app.degraded?.let { Notice(it) }
                        Box(Modifier.fillMaxWidth().heightIn(min = if (app.degraded == null) room else 320.dp).padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                PowerRing(
                                    text = text,
                                    state = when { spinning -> RingState.Spinning; st.status == TunnelStatus.UP -> RingState.Up; else -> RingState.Idle },
                                    enabled = !app.busy,
                                    description = if (on) "Отключить ${tunnel.name}" else "Подключить ${tunnel.name}",
                                    onClick = onPower,
                                )
                                st.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
                            }
                        }
                    }
                }
            }
            if (dim > 0f) {
                Box(Modifier.fillMaxSize().background(scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onCloseList))
            }
            Column(Modifier.align(Alignment.BottomCenter)) {
                AnimatedVisibility(
                    visible = listOpen,
                    enter = slideInVertically(tween(320, easing = EmphasizedDecelerate)) { it },
                    exit = slideOutVertically(tween(200, easing = EmphasizedAccelerate)) { it },
                ) {
                    ServerSheet(app, tunnel.id, onPick, onAdd, onRemove, onCloseList, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
                }
            }
        }
        // The bar's strip dims with the page but the bar itself stays lit; the usage line only fades out, never collapses.
        Column(Modifier.fillMaxWidth().background(scrim)) {
            UsageLine(usageItems(st, settings, nowMs)?.takeIf { !listOpen })
            ServerBar(
                tunnel, expanded = listOpen, ping = ping.text, canPing = st.status == TunnelStatus.UP && !ping.busy,
                onToggle = if (listOpen) onCloseList else onOpenList, onPing = onPing, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
            )
        }
    }
}

/**
 * Servers to pick from. With nothing running a row only selects the server for the ring; with a tunnel up it switches.
 * A card with a handle that can be pulled down to close it.
 */
@Composable
fun ServerSheet(
    app: AppState,
    currentId: String?,
    onPick: (String) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Tunnel) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pull by remember { mutableFloatStateOf(0f) }
    val closeAt = with(LocalDensity.current) { 96.dp.toPx() }
    Surface(
        modifier.widthIn(max = 640.dp).fillMaxWidth().offset { IntOffset(0, pull.roundToInt()) },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (pull > closeAt) onClose() else pull = 0f },
                        onDragCancel = { pull = 0f },
                    ) { _, drag -> pull = (pull + drag).coerceAtLeast(0f) }
                },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(width = 32.dp, height = 4.dp).clip(PillShape).background(MaterialTheme.sen.outline))
                Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Серверы", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).clickable(role = Role.Button, onClick = onAdd).semantics { contentDescription = "Добавить сервер" },
                        contentAlignment = Alignment.Center,
                    ) { SenIconImage(SenIcon.Plus, size = 18.dp, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(app.tunnels, key = { it.id }) { t ->
                    val state = app.states[t.id] ?: TunnelState(t.id, TunnelStatus.DOWN)
                    val current = t.id == currentId
                    val ink = if (current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        contentColor = ink,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box {
                            Column(
                                Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = !app.busy) { onPick(t.id) }.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 56.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                            ) {
                                Text(t.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                ServerSubline(t, tint = if (current) ink.copy(alpha = 0.8f) else MaterialTheme.sen.onSurfaceMuted)
                            }
                            SenIconButton(
                                SenIcon.Trash, if (isOn(state)) "Сначала отключите" else "Удалить ${t.name}", { onRemove(t) },
                                danger = true, enabled = !isOn(state), modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
