package org.maeneko.senawg.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maeneko.senawg.ui.theme.screenMargin
import org.maeneko.senawg.core.errors.shownMessage
import org.maeneko.senawg.core.format.formatAgo
import org.maeneko.senawg.core.format.pluralDays
import org.maeneko.senawg.core.ma7.Tone
import org.maeneko.senawg.core.sen.KeyDevice
import org.maeneko.senawg.core.sen.CachedDevices
import org.maeneko.senawg.core.sen.OFFLINE_GRACE_MS
import org.maeneko.senawg.core.sen.SubscriptionStatus
import org.maeneko.senawg.core.sen.SubscriptionView
import org.maeneko.senawg.core.sen.accountName
import org.maeneko.senawg.core.settings.ByteUnits
import org.maeneko.senawg.ui.KeyState
import org.maeneko.senawg.ui.keyDaysDetail
import org.maeneko.senawg.ui.keyDaysSoon
import org.maeneko.senawg.ui.keyDaysText
import org.maeneko.senawg.ui.keyState
import org.maeneko.senawg.ui.keyStateDetail
import org.maeneko.senawg.ui.keyStateText
import org.maeneko.senawg.ui.keyStateTone
import org.maeneko.senawg.ui.keyTrafficFraction
import org.maeneko.senawg.ui.keyTrafficFull
import org.maeneko.senawg.ui.keyTrafficText
import org.maeneko.senawg.ui.components.LocalNavInset
import org.maeneko.senawg.ui.components.BindingsBar
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.components.ErrorText
import org.maeneko.senawg.ui.components.Meter
import org.maeneko.senawg.ui.components.Mono
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenDialog
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.components.rememberPageScroll
import org.maeneko.senawg.ui.theme.sen

private val PLATFORMS = mapOf("macos" to "macOS", "windows" to "Windows", "linux" to "Linux", "android" to "Android", "ios" to "iOS")

/** One character for the round badge of a device: enough to tell the platforms apart at a glance. */
private val PLATFORM_MARK = mapOf("macos" to "M", "windows" to "W", "linux" to "L", "android" to "A", "ios" to "i")

/** Seconds the «Отвязать» button stays locked after the question is asked: a second thought, not a reflex. */
private const val UNBIND_DELAY = 15

/** A device list younger than this is shown as it is: going back and forth between the tabs asks the server nothing. */
private const val DEVICES_FRESH_MS = 5 * 60_000L

/** How long the bar of the slots is left to shrink before the key is removed. */
private const val UNBIND_BAR_MS = 1100L

/**
 * Whether this is the account's own key. MA7 issues one master key per account and names it after the login; other
 * keys (a «Семья» made in the panel) can carry the same login after «#», but are not the account's own.
 */
private fun ownKey(sub: SubscriptionView) = sub.login != null && sub.name == accountName(sub.login)

/** Where a key stands in the list: the account's own, then the others with an account, then the rest. */
private fun keyRank(sub: SubscriptionView) = if (ownKey(sub)) 0 else if (sub.login != null) 1 else 2

/**
 * «Ключ»: the master keys of this phone — who is bound to each, and the one thing that can be done to a device from
 * here: unbind this one. Other devices are only shown; the panel is where they are removed. Several keys are cards
 * side by side, the next one showing its edge, with dots to tell which is shown.
 */
@Composable
fun KeyScreen(
    subscriptions: List<SubscriptionView>,
    runningSubIds: Set<String>,
    nowMs: Long,
    units: ByteUnits,
    cached: (String) -> CachedDevices?,
    load: suspend (String) -> CachedDevices,
    refresh: suspend (String) -> Unit,
    unbind: suspend (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keys = remember(subscriptions) { subscriptions.sortedBy(::keyRank) }
    if (keys.size < 2) {
        Column(modifier.fillMaxSize().verticalScroll(rememberPageScroll()).padding(start = screenMargin(), end = screenMargin(), top = 4.dp, bottom = 4.dp + LocalNavInset.current)) {
            keys.forEach { KeySection(it, it.id in runningSubIds, nowMs, units, cached, load, refresh, unbind) }
        }
        return
    }
    val pager = rememberPagerState { keys.size }
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxSize()) {
        HorizontalPager(
            pager, Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = screenMargin()), pageSpacing = 8.dp, verticalAlignment = Alignment.Top,
            key = { keys[it].id },
        ) { i ->
            val sub = keys[i]
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 4.dp + LocalNavInset.current)) {
                KeySection(sub, sub.id in runningSubIds, nowMs, units, cached, load, refresh, unbind)
            }
        }
        // «‹ • • ›»: which key is shown, and a way to any of them.
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            SenIconButton(SenIcon.Chevron, "Предыдущий ключ", { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, Modifier.rotate(-90f), enabled = pager.currentPage > 0)
            keys.forEachIndexed { i, sub ->
                Box(
                    Modifier.size(32.dp).clickable(onClickLabel = sub.name) { scope.launch { pager.animateScrollToPage(i) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(if (i == pager.currentPage) 8.dp else 6.dp).clip(CircleShape)
                            .background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.sen.outline),
                    )
                }
            }
            SenIconButton(SenIcon.Chevron, "Следующий ключ", { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, Modifier.rotate(90f), enabled = pager.currentPage < keys.size - 1)
        }
    }
}

@Composable
private fun KeySection(
    sub: SubscriptionView,
    running: Boolean,
    nowMs: Long,
    units: ByteUnits,
    cached: (String) -> CachedDevices?,
    load: suspend (String) -> CachedDevices,
    refresh: suspend (String) -> Unit,
    unbind: suspend (String) -> Unit,
) {
    // The last known list stands at once; the fresh one replaces it when the server answers.
    var info by remember(sub.id) { mutableStateOf(cached(sub.id)) }
    var error by remember(sub.id) { mutableStateOf<String?>(null) }
    // Fresh: younger than DEVICES_FRESH_MS, and not older than the last word from the server (a poll, «Обновить настройки»).
    fun stale() = info.let { it == null || System.currentTimeMillis() - it.at >= DEVICES_FRESH_MS || sub.checkedAt > it.at }
    var loading by remember(sub.id) { mutableStateOf(stale()) }
    var refreshing by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var unbinding by remember { mutableStateOf(false) }
    var wait by remember { mutableIntStateOf(UNBIND_DELAY) }
    val scope = rememberCoroutineScope()

    // The days left change on their own: the clock is read again every minute, and the server is not asked for them.
    var clock by remember(sub.id) { mutableLongStateOf(nowMs) }
    LaunchedEffect(sub.id) {
        while (true) {
            delay(60_000)
            clock = System.currentTimeMillis()
        }
    }
    val now = maxOf(nowMs, clock)

    // The countdown runs while the question is open, and starts over each time it is asked.
    LaunchedEffect(confirming) {
        if (!confirming) return@LaunchedEffect
        wait = UNBIND_DELAY
        while (wait > 0) { delay(1000); wait-- }
    }

    // On opening, unless the list on hand is fresh, and again whenever the server has just been heard from (a refresh, a poll).
    LaunchedEffect(sub.id, sub.checkedAt) {
        if (!stale()) return@LaunchedEffect
        loading = true
        try {
            info = load(sub.id)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.shownMessage()
        } finally {
            loading = false
        }
    }

    val data = info?.devices
    val used = if (data == null) 0f else minOf(1f, data.devices.size.toFloat() / maxOf(1, data.limit))
    val limits = sub.limits
    val state = keyState(limits, sub.status, now)
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.sen.surfaceBright,
        border = BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
    ) {
        // A list that came in (or changed) grows the card smoothly instead of pushing everything under it in one frame.
        Column(Modifier.animateContentSize(SenMotion.defaultSpatial()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // As the account in «Профиль»: the name monospaced (it is the login, half digits), the capsule level with the middle of its
                // digits, and the line as tall as the one there with its buttons, so the two cards read the same from tab to tab.
                Row(Modifier.heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val digitsMid = with(LocalDensity.current) { 7.3.sp.roundToPx() }
                    Text(
                        sub.name.ifEmpty { "Мастер-ключ" }, Modifier.weight(1f, fill = false).alignBy { it[LastBaseline] - digitsMid }, fontFamily = Mono,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    // The state of the key itself: an ended plan, spent traffic, a stop from the panel. The date behind it
                    // belongs to a reader, not to the line: the card has no room for a third one.
                    StateCapsule(state, keyStateDetail(limits, sub.status, now), Modifier.alignBy { it.measuredHeight / 2 })
                } }
                Text(
                    if (sub.checkedAt > 0) "Проверено ${formatAgo(sub.checkedAt / 1000, now)}" else "Ещё не проверялся",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
                )
                // Without the key's server its servers work for OFFLINE_GRACE_MS after its last answer, then not until it answers.
                if (sub.status == SubscriptionStatus.OFFLINE) {
                    val left = sub.checkedAt + OFFLINE_GRACE_MS - now
                    val days = (left / 86_400_000L).toInt()
                    Text(
                        when {
                            left <= 0 -> "Нет связи больше 3 дней — серверы ключа не работают, пока он не ответит"
                            days >= 1 -> "Без связи серверы ключа работают ещё ${pluralDays(days)}"
                            else -> "Без связи серверы ключа работают ещё ${maxOf(1, left / 3_600_000L)} ч"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (left <= 0) MaterialTheme.colorScheme.error else MaterialTheme.sen.onSurfaceMuted,
                    )
                }
                // The plan's end and traffic, when the server keeps any for this key: the days on the right, the traffic
                // under the name, its bar where there is a figure to fill it with. A key with no plan gets none of this.
                if (limits != null && (limits.expiresAtMs != null || limits.limitBytes != null)) {
                    Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                keyTrafficText(limits, units).orEmpty(), Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            val days = keyDaysText(limits.expiresAtMs, now)
                            if (days != null) DaysCapsule(days, keyDaysSoon(limits.expiresAtMs, now), keyDaysDetail(limits.expiresAtMs, now))
                        }
                        keyTrafficFraction(limits)?.let { Meter(it, full = keyTrafficFull(limits)) }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.sen.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text("Устройства", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp))
                if (data != null) Text("${data.devices.size} из ${data.limit}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            }
            if (data != null) Meter(used, full = used >= 1f, Modifier.padding(horizontal = 4.dp).padding(top = 0.dp))
            error?.let { ErrorText(it, Modifier.padding(horizontal = 4.dp)) }
            if (data != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { data.devices.forEach { DeviceRow(it, nowMs) } }
            } else if (loading) {
                Text("Загрузка…", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            }

            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.sen.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SenButton(
                    if (refreshing) "Обновляю…" else "Обновить настройки",
                    { scope.launch { refreshing = true; try { refresh(sub.id) } finally { refreshing = false } } },
                    variant = BtnVariant.Tonal, block = true, enabled = !refreshing,
                )
                SenButton("Отвязать это устройство", { confirming = true }, variant = BtnVariant.Danger, icon = SenIcon.Trash, block = true, enabled = !running)
            }
            if (running) {
                Text(
                    "Сначала отключитесь от серверов ключа.",
                    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = MaterialTheme.sen.onSurfaceMuted,
                )
            }
        }
    }

    if (confirming) {
        SenDialog(
            title = "Отвязать это устройство?",
            onClose = { if (!unbinding) confirming = false },
            actions = {
                SenButton("Оставить", { confirming = false }, variant = BtnVariant.Tonal, enabled = !unbinding)
                SenButton(
                    if (wait > 0) "Отвязать ($wait)" else "Отвязать",
                    {
                        unbinding = true
                        scope.launch {
                            try {
                                // The bar gives up the slot before the key goes: once it does, this page is left at once.
                                delay(UNBIND_BAR_MS)
                                unbind(sub.id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                confirming = false
                                error = e.shownMessage()
                            } finally {
                                unbinding = false
                            }
                        }
                    },
                    variant = BtnVariant.Danger, icon = SenIcon.Trash, enabled = !unbinding && wait == 0,
                )
            },
        ) {
            Text(
                "Сервер забудет этот телефон, а место в лимите освободится. Серверы ключа «${sub.name}» и их ключи удалятся с телефона. " +
                    "Чтобы вернуть их, понадобится ссылка sen://.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (data != null) BindingsBar(from = data.devices.size, to = if (unbinding) maxOf(0, data.devices.size - 1) else data.devices.size, limit = data.limit)
        }
    }
}

/**
 * The state of a key in a capsule, drawn as «Профиль» draws the account's: the same tones, the same size. What the
 * capsule cannot say — the reason and the date behind it — is kept for a reader that cannot see the colours.
 */
@Composable
private fun StateCapsule(state: KeyState, detail: String, modifier: Modifier = Modifier) {
    val (bg, fg) = when (keyStateTone(state)) {
        Tone.SUCCESS -> MaterialTheme.sen.okBg to MaterialTheme.sen.okFg
        Tone.WARN -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        Tone.ERROR -> MaterialTheme.sen.errorBg to MaterialTheme.sen.errorFg
        Tone.INFO -> MaterialTheme.sen.neutralBg to MaterialTheme.sen.neutralFg
    }
    Surface(modifier.clearAndSetSemantics { contentDescription = detail }, shape = RoundedCornerShape(50), color = bg, contentColor = fg) {
        Text(
            keyStateText(state), Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1,
        )
    }
}

/** «осталось 12 дней»: a quieter capsule than the state's, the accent one only when the last week is under way. */
@Composable
private fun DaysCapsule(text: String, soon: Boolean, detail: String) {
    Surface(
        Modifier.clearAndSetSemantics { contentDescription = detail },
        shape = RoundedCornerShape(50),
        color = if (soon) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.sen.neutralBg,
        contentColor = if (soon) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.sen.neutralFg,
    ) {
        Text(
            text, Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1,
        )
    }
}

@Composable
private fun DeviceRow(d: KeyDevice, nowMs: Long) {
    val container = if (d.current) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent
    val content = if (d.current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = container,
        contentColor = content,
        border = if (d.current) null else BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .background(if (d.current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        PLATFORM_MARK[d.platform] ?: "?",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                        color = if (d.current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(d.name.ifEmpty { "Без имени" }, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val what = listOfNotNull(PLATFORMS[d.platform] ?: d.platform.ifEmpty { null }, d.version.takeIf { it.isNotEmpty() }?.let { "v$it" }).joinToString(" ").ifEmpty { "неизвестно" }
                    val seen = d.lastSeen?.let { "активность ${formatAgo(it, nowMs)}" } ?: "ещё не выходило на связь"
                    Text(
                        "$what · $seen", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = if (d.current) content.copy(alpha = 0.8f) else MaterialTheme.sen.onSurfaceMuted,
                    )
                }
            }
            if (d.current) {
                Surface(Modifier.padding(start = 48.dp), shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.onPrimaryContainer, contentColor = MaterialTheme.colorScheme.primaryContainer) {
                    Text("это устройство", Modifier.padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium))
                }
            }
        }
    }
}
