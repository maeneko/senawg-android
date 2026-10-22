package org.maeneko.senawg.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.format.formatBytes
import org.maeneko.senawg.core.format.formatUptime
import org.maeneko.senawg.core.ma7.AppNotice
import org.maeneko.senawg.core.ma7.AppView
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.sen.SubscriptionStatus
import org.maeneko.senawg.core.sen.SubscriptionView
import org.maeneko.senawg.core.settings.TrafficView
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.core.tunnel.TunnelState
import org.maeneko.senawg.core.tunnel.TunnelStatus
import org.maeneko.senawg.core.update.UpdateState
import org.maeneko.senawg.ui.PingModel
import org.maeneko.senawg.ui.components.EmphasizedAccelerate
import org.maeneko.senawg.ui.components.EmphasizedDecelerate
import org.maeneko.senawg.ui.components.Notice
import org.maeneko.senawg.ui.components.NoticeList
import org.maeneko.senawg.ui.components.PowerRing
import org.maeneko.senawg.ui.components.RingState
import org.maeneko.senawg.ui.components.RoutingEditor
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.components.SenIconImage
import org.maeneko.senawg.ui.components.ServerBar
import org.maeneko.senawg.ui.components.ServerSubline
import org.maeneko.senawg.ui.components.UpdatePill
import org.maeneko.senawg.ui.components.UsageLine
import org.maeneko.senawg.ui.components.rememberPageScroll
import org.maeneko.senawg.ui.theme.PillShape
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
    state.since?.let { items += formatUptime(it, nowMs) }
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
    onPing: () -> Unit,
    listOpen: Boolean,
    header: @Composable () -> Unit = {},
    notices: List<AppNotice> = emptyList(),
    onDismissNotice: (String) -> Unit = {},
    onOpenView: (AppView) -> Unit = {},
    routing: String = "",
    routingOn: Boolean = false,
    onOpenRouting: () -> Unit = {},
    routingStale: Boolean = false,
    onReconnect: () -> Unit = {},
    update: UpdateState = UpdateState.Idle(null),
    onUpdate: () -> Unit = {},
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
    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize()) {
                header()
                // The ring is centred in what is left under the header, as the desktop's hero is; a notice above it scrolls the page a little.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val room = maxHeight
                    Column(Modifier.fillMaxSize().verticalScroll(rememberPageScroll()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (notices.isNotEmpty()) NoticeList(notices, onDismissNotice, onOpenView)
                        app.degraded?.let { Notice(it) }
                        if (routingStale && on) Notice("Правила маршрутизации изменились и пока не действуют.", action = "Переподключиться" to onReconnect)
                        Box(Modifier.fillMaxWidth().heightIn(min = if (app.degraded == null && notices.isEmpty() && !(routingStale && on)) room else 320.dp).padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                PowerRing(
                                    text = text,
                                    state = when { spinning -> RingState.Spinning; st.status == TunnelStatus.UP -> RingState.Up; else -> RingState.Idle },
                                    enabled = !app.busy,
                                    description = if (on) "Отключить ${tunnel.name}" else "Подключить ${tunnel.name}",
                                    onClick = onPower,
                                )
                                if (routing.isNotEmpty()) RoutingChip(routing, routingOn, onOpenRouting)
                                st.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
                            }
                        }
                    }
                }
            }
        }
        // The bar's strip dims with the page but the bar itself stays lit; the usage line only fades out, never collapses.
        Column(Modifier.fillMaxWidth()) {
            // On the bar's left edge, over the usage line.
            UpdatePill(update, onUpdate, Modifier.padding(horizontal = 16.dp))
            UsageLine(usageItems(st, settings, nowMs)?.takeIf { !listOpen })
            ServerBar(
                tunnel, expanded = listOpen, ping = ping.text, canPing = st.status == TunnelStatus.UP && !ping.busy,
                onToggle = onOpenList, onPing = onPing, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
        }
    }
}

/** What a master key's group says under its name: the state the person can act on, if any. */
private fun groupNote(sub: SubscriptionView?): String? = when {
    sub == null -> null
    sub.status == SubscriptionStatus.REVOKED -> "отозван"
    sub.pendingRev -> "есть новые настройки"
    sub.status == SubscriptionStatus.OFFLINE -> "нет связи с сервером ключа"
    else -> null
}

private sealed interface ListItem {
    data class Row(val tunnel: Tunnel) : ListItem
    data class Group(val subId: String, val tunnels: List<Tunnel>) : ListItem
}

/** Servers of one master key sit together, in a block of their own under the key's name, wherever the first of them stood. */
private fun listItems(tunnels: List<Tunnel>): List<ListItem> {
    val items = ArrayList<ListItem>()
    val groups = LinkedHashMap<String, MutableList<Tunnel>>()
    for (t in tunnels) {
        val subId = t.source?.subId
        if (subId == null) {
            items += ListItem.Row(t)
            continue
        }
        groups.getOrPut(subId) { ArrayList<Tunnel>().also { items += ListItem.Group(subId, it) } } += t
    }
    return items
}

/**
 * «Маршрутизация» from the chip under the ring: «Простой» and «Продвинутый», one switch. While the VPN is on it is only shown: a change
 * would need a new connection, so it waits for the VPN to be off.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutingSheet(value: RoutingSettings, onChange: ((RoutingSettings) -> RoutingSettings) -> Unit, strictPrivateDns: Boolean, locked: Boolean, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        scrimColor = MaterialTheme.sen.scrim,
    ) {
        // The keyboard comes up under the fields: the sheet scrolls above it.
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var advancedOpen by rememberSaveable { mutableStateOf(value.mode == RoutingMode.RULES) }
            Row(Modifier.padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Маршрутизация", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                // Back from «Продвинутые» to the lists: a square button, as the checklist rows have.
                androidx.compose.animation.AnimatedVisibility(
                    advancedOpen,
                    enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.8f),
                    exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = 0.8f),
                ) { Surface(
                    onClick = { advancedOpen = false },
                    modifier = Modifier.size(40.dp).semantics { contentDescription = "Назад" },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) { SenIconImage(SenIcon.Back, size = 20.dp) }
                } }
            }
            Text(
                "Какие сайты и приложения идут через VPN, а какие напрямую.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            )
            if (locked) Notice("Чтобы изменить маршрутизацию, отключите VPN", modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
            RoutingEditor(value, onChange, strictPrivateDns, locked, advancedOpen, { advancedOpen = it })
        }
    }
}

/** Servers to pick from. With nothing running a row only selects the server for the ring; with a tunnel up it switches. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerSheet(
    app: AppState,
    keys: List<SubscriptionView>,
    currentId: String?,
    onPick: (String) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Tunnel) -> Unit,
    onDismiss: () -> Unit,
) {
    @Composable
    fun ServerRow(t: Tunnel, grouped: Boolean) {
        val state = app.states[t.id] ?: TunnelState(t.id, TunnelStatus.DOWN)
        val current = t.id == currentId
        Surface(
            shape = MaterialTheme.shapes.small,
            color = if (current) MaterialTheme.colorScheme.secondaryContainer else if (grouped) MaterialTheme.sen.surfaceBright else MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f).clickable(enabled = !app.busy) { onPick(t.id) }.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
                ) {
                    Text(t.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ServerSubline(t)
                }
                // A card of a master key cannot be told apart from the key: removing it unbinds the whole key (Key tab).
                if (!grouped) SenIconButton(
                    SenIcon.Trash, if (isOn(state)) "Сначала отключите" else "Удалить ${t.name}", { onRemove(t) },
                    danger = true, enabled = !isOn(state), modifier = Modifier.padding(end = 4.dp),
                ) else Box(Modifier.size(8.dp))
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        scrimColor = MaterialTheme.sen.scrim,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Серверы", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            SenIconButton(SenIcon.Plus, "Добавить сервер", onAdd)
        }
        val items = remember(app.tunnels) { listItems(app.tunnels) }
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(items, key = { if (it is ListItem.Row) it.tunnel.id else (it as ListItem.Group).subId }) { item ->
                when (item) {
                    is ListItem.Row -> ServerRow(item.tunnel, grouped = false)
                    is ListItem.Group -> {
                        val sub = keys.find { it.id == item.subId }
                        val note = groupNote(sub)
                        Surface(
                            Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.sen.surfaceBright,
                            border = BorderStroke(1.dp, MaterialTheme.sen.outline),
                        ) {
                            Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    SenIconImage(SenIcon.Key, size = 14.dp, tint = MaterialTheme.sen.onSurfaceMuted)
                                    Text(
                                        sub?.name ?: item.tunnels.first().name, Modifier.weight(1f, fill = false),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    if (note != null) {
                                        Spacer(Modifier.weight(1f))
                                        Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer, maxLines = 1)
                                    }
                                }
                                item.tunnels.forEach { ServerRow(it, grouped = true) }
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.heightIn(min = 16.dp))
    }
}

/** What the rules do now, under the ring; a tap opens the editor. */
@Composable
private fun RoutingChip(text: String, on: Boolean, onClick: () -> Unit) {
    // The desktop's quiet pill: a hairline and a shield, the accent only while a list is in force.
    val tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.sen.onSurfaceMuted
    Surface(
        Modifier.clip(org.maeneko.senawg.ui.theme.PillShape).clickable(role = Role.Button, onClick = onClick),
        shape = org.maeneko.senawg.ui.theme.PillShape,
        color = Color.Transparent,
        contentColor = tint,
        border = BorderStroke(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.sen.outlineVariant),
    ) {
        Row(Modifier.heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SenIconImage(SenIcon.Shield, size = 16.dp, tint = tint)
            Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
