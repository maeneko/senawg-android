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
import androidx.compose.foundation.layout.width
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
import org.maeneko.senawg.ui.theme.screenMargin
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.ma7.AppNotice
import org.maeneko.senawg.core.ma7.AppView
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.RoutingSummary
import org.maeneko.senawg.core.sen.SubscriptionStatus
import org.maeneko.senawg.core.sen.SubscriptionView
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.tunnel.AppState
import org.maeneko.senawg.core.tunnel.TunnelState
import org.maeneko.senawg.core.tunnel.TunnelStatus
import org.maeneko.senawg.core.update.UpdateState
import org.maeneko.senawg.ui.PingModel
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.LocalNavInset
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.ErrorText
import org.maeneko.senawg.ui.components.Notice
import org.maeneko.senawg.ui.components.NoticeList
import org.maeneko.senawg.ui.components.PowerRing
import org.maeneko.senawg.ui.components.RingState
import org.maeneko.senawg.ui.components.RoutingChip
import org.maeneko.senawg.ui.components.RoutingEditor
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.components.SenIconImage
import org.maeneko.senawg.ui.components.ServerBar
import org.maeneko.senawg.ui.components.ServerSubline
import org.maeneko.senawg.ui.components.UpdatePill
import org.maeneko.senawg.ui.components.UsagePills
import org.maeneko.senawg.ui.components.usagePills
import org.maeneko.senawg.ui.components.rememberPageScroll
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.sen

private fun isOn(s: TunnelState) = s.status == TunnelStatus.UP || s.status == TunnelStatus.CONNECTING

/** The notice above the ring while the routing is out of date: its words and the button it offers, if any. */
data class StaleRoutingNotice(val text: String, val actionLabel: String?)

/**
 * While the app is reconnecting on its own the notice only says what is happening; once its tries are spent, the person gets
 * the button that does the same by hand.
 */
fun staleRoutingNotice(auto: Boolean): StaleRoutingNotice = if (auto) {
    StaleRoutingNotice("Правила маршрутизации изменились — переподключаюсь, чтобы они заработали.", null)
} else {
    StaleRoutingNotice("Правила маршрутизации изменились и пока не действуют.", "Переподключиться")
}

/**
 * Under the set's card in the routing sheet: where its rules are changed, and how to get the free editor back. The editor is
 * not offered while a set is in force — any edit there would take the set out of force.
 */
fun activeSetHint(): String = "Набор меняется только в «Конфигурации». Для ручной правки нажмите там «По умолчанию»."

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
    routingAuto: Boolean = false,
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
                    // A notice above the ring is the only thing that can push the page past its own height. Without one
                    // the ring fills the room exactly, so a scroller would only swallow the drag and stretch the page
                    // for nothing — the bar already reserves its own strip under this box.
                    val crowded = notices.isNotEmpty() || app.degraded != null || (routingStale && on)
                    val scroller = if (crowded) Modifier.verticalScroll(rememberPageScroll()) else Modifier
                    Column(Modifier.fillMaxSize().then(scroller).padding(start = screenMargin(), end = screenMargin()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (notices.isNotEmpty()) NoticeList(notices, onDismissNotice, onOpenView)
                        app.degraded?.let { Notice(it) }
                        if (routingStale && on) {
                            val stale = staleRoutingNotice(routingAuto)
                            Notice(
                                stale.text,
                                action = stale.actionLabel?.let { it to onReconnect },
                                actionIcon = if (stale.actionLabel != null) SenIcon.Refresh else null,
                            )
                        }
                        Box(Modifier.fillMaxWidth().heightIn(min = if (app.degraded == null && notices.isEmpty() && !(routingStale && on)) room else 320.dp).padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                PowerRing(
                                    text = text,
                                    state = when { spinning -> RingState.Spinning; st.status == TunnelStatus.UP -> RingState.Up; else -> RingState.Idle },
                                    enabled = !app.busy,
                                    description = if (on) "Отключить ${tunnel.name}" else "Подключить ${tunnel.name}",
                                    onClick = onPower,
                                )
                                if (routing.isNotEmpty()) RoutingChip(RoutingSummary(routing, routingOn), onOpenRouting)
                                st.error?.let { ErrorText(it, textAlign = TextAlign.Center) }
                            }
                        }
                    }
                }
            }
        }
        // The bar's strip dims with the page but the bar itself stays lit.
        Column(Modifier.fillMaxWidth().padding(bottom = LocalNavInset.current)) {
            // The age and the traffic of this very connection, on the bar's own left edge and in the column above
            // it, as on the desktop: the numbers, then the update capsule, then the bar. The start inset is the bar's
            // 16 dp margin plus the 20 dp its text sits in, so the pills line up with the server name below them.
            UsagePills(usagePills(st, settings, nowMs), Modifier.padding(start = 36.dp, end = 16.dp, bottom = 8.dp))
            // On the bar's left edge, over the bar itself.
            UpdatePill(update, onUpdate, Modifier.padding(horizontal = screenMargin()))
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
    /**
     * The servers without a master key of their own: they read as one more group, just a headless one, so the
     * list segments them like a key's servers — that is how the desktop draws the same run.
     */
    data class Singles(val tunnels: List<Tunnel>) : ListItem
    data class Group(val subId: String, val tunnels: List<Tunnel>) : ListItem
}

/** Servers of one master key sit together, in a block of their own under the key's name, wherever the first of them stood. */
private fun listItems(tunnels: List<Tunnel>): List<ListItem> {
    val items = ArrayList<ListItem>()
    val groups = LinkedHashMap<String, MutableList<Tunnel>>()
    var singles: MutableList<Tunnel>? = null
    for (t in tunnels) {
        val subId = t.source?.subId
        if (subId == null) {
            val block = singles ?: ArrayList<Tunnel>().also { singles = it; items += ListItem.Singles(it) }
            block += t
            continue
        }
        groups.getOrPut(subId) { ArrayList<Tunnel>().also { items += ListItem.Group(subId, it) } } += t
    }
    return items
}

/**
 * The ends of a block carry the tile's corner, the seams inside it none: the rows of one block read as one
 * card cut into pieces, exactly as on the desktop (2dp of ground showing between the pieces).
 */
private fun segmentShape(index: Int, count: Int): androidx.compose.ui.graphics.Shape = when {
    count == 1 -> RoundedCornerShape(16.dp)
    index == 0 -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    index == count - 1 -> RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
    else -> androidx.compose.ui.graphics.RectangleShape
}

/**
 * «Маршрутизация» from the chip under the ring: «Простой» and «Продвинутый», one switch. While the VPN is on it is only shown: a change
 * needs a new connection, so it waits for the VPN to be off. With a named set of rules in force the sheet shows the set instead of the
 * editor: any edit there would take the set out of force, so the way to the rules is «Конфигурация».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutingSheet(
    value: RoutingSettings,
    onChange: ((RoutingSettings) -> RoutingSettings) -> Unit,
    strictPrivateDns: Boolean,
    locked: Boolean,
    activeSet: String? = null,
    activeSetSummary: String? = null,
    onDismiss: () -> Unit,
    onOpenConfig: () -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        scrimColor = MaterialTheme.sen.scrim,
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
        // The keyboard comes up under the fields: the sheet scrolls above it.
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var advancedOpen by rememberSaveable { mutableStateOf(value.mode == RoutingMode.RULES) }
            Row(Modifier.padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Маршрутизация", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                // Back from «Продвинутые» to the lists: a square button, as the checklist rows have.
                androidx.compose.animation.AnimatedVisibility(
                    advancedOpen,
                    // The button is a small surface: it pops on the fast spatial spring and fades on the fast effects one.
                    enter = androidx.compose.animation.fadeIn(SenMotion.fastEffects()) +
                        androidx.compose.animation.scaleIn(SenMotion.fastSpatial(), initialScale = 0.8f),
                    exit = androidx.compose.animation.fadeOut(SenMotion.fastEffects()) +
                        androidx.compose.animation.scaleOut(SenMotion.fastSpatial(), targetScale = 0.8f),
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
            // A set in force: the set itself, and the way to the rules. The editor, and the plate above it, stay away.
            if (activeSet != null) ActiveSetCard(activeSet, activeSetSummary, onOpenConfig)
            else {
                if (locked) Notice("Чтобы изменить маршрутизацию, отключите VPN", modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
                RoutingEditor(value, onChange, strictPrivateDns, locked, advancedOpen, { advancedOpen = it })
            }
        }
        // Pinned under the editor: a long list must not push the way to the sets out of reach. It is not blocked while
        // the VPN is on — looking at the sets and exporting the rules is always allowed. Under a set the card above is
        // the way to «Конфигурация», so a second button here would only repeat it.
        if (activeSet == null) SenButton(
            "Конфигурация", onOpenConfig, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp),
            variant = BtnVariant.Tonal, icon = SenIcon.Sliders, trailingIcon = SenIcon.Forward,
        )
        }
    }
}

/**
 * The routing sheet with a set in force: the set, what it holds, and the way to change it — no control that could take the set out
 * of force. Its rules are changed in «Конфигурация», with the same card the sets are listed by there.
 */
@Composable
private fun ActiveSetCard(name: String, summary: String?, onOpenConfig: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = MaterialTheme.shapes.medium,
        color = scheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(scheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { SenIconImage(SenIcon.Sliders, size = 22.dp, tint = scheme.onPrimaryContainer) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (summary != null) Text(
                        summary, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.sen.onSurfaceMuted, maxLines = 1,
                    )
                }
            }
            SenButton("Конфигурация", onOpenConfig, variant = BtnVariant.Tonal, icon = SenIcon.Settings, block = true)
            Text(activeSetHint(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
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
        // The desktop's line under the title: it shows only when a tap will really move the tunnel over, not merely choose.
        if (app.activeId != null && !app.busy) {
            Text(
                "Выбор другого сервера сразу переключит на него.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 10.dp),
            )
        }
        val items = remember(app.tunnels) { listItems(app.tunnels) }
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { if (it is ListItem.Singles) "singles" else (it as ListItem.Group).subId }) { item ->
                // A server added, removed or regrouped slides its neighbours to their new places.
                Box(Modifier.animateItem()) {
                    when (item) {
                        is ListItem.Singles -> ServerBlock(app, item.tunnels, head = null, currentId, onPick, onRemove)
                        is ListItem.Group -> {
                            val sub = keys.find { it.id == item.subId }
                            ServerBlock(app, item.tunnels, head = { GroupHead(sub?.name ?: item.tunnels.first().name, groupNote(sub)) }, currentId, onPick, onRemove)
                        }
                    }
                }
            }
        }
        Box(Modifier.heightIn(min = 16.dp))
    }
}

/** One block of servers: the key's quiet name over its card, or nothing over the keyless run. */
@Composable
private fun ServerBlock(
    app: AppState,
    tunnels: List<Tunnel>,
    head: (@Composable () -> Unit)?,
    currentId: String?,
    onPick: (String) -> Unit,
    onRemove: (Tunnel) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        head?.invoke()
        Column(Modifier.padding(top = if (head == null) 0.dp else 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            tunnels.forEachIndexed { i, t ->
                ServerTile(
                    tunnel = t,
                    state = app.states[t.id] ?: TunnelState(t.id, TunnelStatus.DOWN),
                    current = t.id == currentId,
                    removable = t.source == null,
                    shape = segmentShape(i, tunnels.size),
                    enabled = !app.busy,
                    onPick = { onPick(t.id) },
                    onRemove = { onRemove(t) },
                )
            }
        }
    }
}

/** The master key's name over its block: the quiet label of the desktop, not a card of its own. */
@Composable
private fun GroupHead(name: String, note: String?) {
    Row(
        // Nudged in off the card's edge: flush at 2dp the label read as part of the seams; at the rows' own 10dp
        // inset it sits over the card like the rows' content, which is where the eye expects a group's name.
        Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("мастер-ключ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
        Text(
            name, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (note != null) {
            Spacer(Modifier.weight(1f))
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer, maxLines = 1)
        }
    }
}

/**
 * One server as the desktop's modern tile: the round tag before the name — the key's own glyph for its servers,
 * the globe for the standalone ones — the version over the address, the current one in the tonal fill.
 */
@Composable
private fun ServerTile(
    tunnel: Tunnel,
    state: TunnelState,
    current: Boolean,
    removable: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    enabled: Boolean,
    onPick: () -> Unit,
    onRemove: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (current) scheme.onPrimaryContainer else scheme.onSurface
    Surface(
        shape = shape,
        color = if (current) scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = ink,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onPick)
                .padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (current) ink.copy(alpha = 0.14f) else scheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                SenIconImage(if (removable) SenIcon.Globe else SenIcon.Key, size = 22.dp, tint = if (current) ink else MaterialTheme.sen.onSurfaceMuted)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tunnel.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ServerSubline(tunnel, tint = if (current) ink.copy(alpha = 0.8f) else MaterialTheme.sen.onSurfaceMuted, versionFirst = true)
            }
            // A card of a master key cannot be told apart from the key: removing it unbinds the whole key (Key tab).
            if (removable) SenIconButton(
                SenIcon.Trash, if (isOn(state)) "Сначала отключите" else "Удалить ${tunnel.name}", onRemove,
                danger = true, enabled = !isOn(state),
            )
        }
    }
}
