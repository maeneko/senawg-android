package org.maeneko.senawg.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.core.format.formatAgo
import org.maeneko.senawg.core.format.formatBytes
import org.maeneko.senawg.core.settings.ByteUnits
import org.maeneko.senawg.core.update.UpdateState
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.sen

/** What the «Обновления» card needs from the screen: the state of the update, and what its buttons do. */
data class UpdateUi(
    val state: UpdateState,
    val nowMs: Long,
    val auto: Boolean,
    val onAuto: (Boolean) -> Unit,
    val onCheck: () -> Unit,
    /** Fetches what was found, or goes on with a paused download. */
    val onDownload: () -> Unit,
    val onPause: () -> Unit,
    val onInstall: () -> Unit,
)

private enum class Look { Ok, New, Busy, Error }

private class Head(val icon: SenIcon?, val look: Look, val title: String)

private fun head(state: UpdateState, version: String): Head = when (state) {
    is UpdateState.Idle -> Head(SenIcon.Check, Look.Ok, "SenAWG $version — последняя версия")
    UpdateState.Checking -> Head(null, Look.Busy, "Проверяем обновления…")
    is UpdateState.Available -> Head(SenIcon.Down, Look.New, "Доступна SenAWG ${state.version}")
    is UpdateState.Downloading -> Head(SenIcon.Down, Look.Busy, "Загружается SenAWG ${state.version}")
    is UpdateState.Paused -> Head(SenIcon.Pause, Look.New, "Загрузка SenAWG ${state.version} на паузе")
    is UpdateState.Ready -> Head(SenIcon.Up, Look.New, "SenAWG ${state.version} готова к установке")
    is UpdateState.Installing -> Head(null, Look.Busy, "Устанавливаем SenAWG ${state.version}…")
    is UpdateState.Failed -> Head(SenIcon.Close, Look.Error, if (state.installing) "Не удалось установить обновление" else "Не удалось проверить обновления")
}

/**
 * «Обновления». Checking and downloading happen by themselves (on a network that costs nothing); the one thing the person decides is
 * when to install, because Android asks once and the VPN drops for a few seconds.
 */
@Composable
fun UpdateCard(ui: UpdateUi, version: String, units: ByteUnits) {
    val state = ui.state
    val h = head(state, version)
    val (bg, fg) = when (h.look) {
        Look.Ok -> MaterialTheme.sen.okBg to MaterialTheme.sen.okFg
        Look.New -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        Look.Busy -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.primary
        Look.Error -> MaterialTheme.sen.errorBg to MaterialTheme.sen.errorFg
    }
    SettingsGroup("Обновления") {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                if (h.icon == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = fg)
                else SenIconImage(h.icon, size = 20.dp, tint = fg)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(h.title, style = MaterialTheme.typography.titleSmall)
                val hint: String? = when (state) {
                    is UpdateState.Idle -> when {
                        state.checkedAt == null -> if (ui.auto) "Ещё не проверялось" else "Автоматически не проверяется"
                        ui.nowMs - state.checkedAt < 60_000 -> "Проверено только что"
                        else -> "Проверено ${formatAgo(state.checkedAt / 1000, ui.nowMs)}"
                    }
                    UpdateState.Checking -> null
                    is UpdateState.Available -> "Загрузка — ${formatBytes(state.total, units)}."
                    is UpdateState.Downloading -> "${formatBytes(state.received, units)} из ${formatBytes(state.total, units)}"
                    is UpdateState.Paused -> "${formatBytes(state.received, units)} из ${formatBytes(state.total, units)}. Продолжится с того же места."
                    is UpdateState.Ready -> "Android спросит подтверждение; если VPN включён, он прервётся на несколько секунд и подключится снова сам."
                    is UpdateState.Installing -> "Подтвердите установку в окне Android."
                    is UpdateState.Failed -> null
                }
                hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted) }
                // Why it failed, or why it still waits: with the code of the error, as everywhere.
                val said = (state as? UpdateState.Failed)?.message ?: (state as? UpdateState.Ready)?.message
                said?.let { ErrorText(it, color = MaterialTheme.sen.onSurfaceMuted) }
                // Filling as the file comes, then running on its own while Android installs it.
                when (state) {
                    is UpdateState.Downloading -> LinearProgressIndicator(
                        progress = { if (state.total > 0) (state.received.toFloat() / state.total).coerceIn(0f, 1f) else 0f },
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    is UpdateState.Paused -> LinearProgressIndicator(
                        progress = { if (state.total > 0) (state.received.toFloat() / state.total).coerceIn(0f, 1f) else 0f },
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                    is UpdateState.Installing -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                    else -> Unit
                }
            }
        }
        // On the title's left edge, as the rest of the group: the group's own padding is 12 dp short of it. As far below the status as the status is
        // below the title, and set off from the switch, so it does not read as part of it.
        val at = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
        when (state) {
            is UpdateState.Available -> SenButton("Скачать обновление", ui.onDownload, at, icon = SenIcon.Down)
            // Pause and go on across the whole card: the one thing to do while it downloads.
            is UpdateState.Downloading -> SenButton("Пауза", ui.onPause, at.fillMaxWidth(), variant = BtnVariant.Tonal, icon = SenIcon.Pause)
            is UpdateState.Paused -> SenButton("Продолжить загрузку", ui.onDownload, at.fillMaxWidth(), icon = SenIcon.Play)
            is UpdateState.Ready -> SenButton("Установить и перезапустить", ui.onInstall, at, icon = SenIcon.Up)
            is UpdateState.Failed -> SenButton("Повторить", ui.onCheck, at, variant = BtnVariant.Tonal)
            is UpdateState.Idle -> SenButton("Проверить обновления", ui.onCheck, at, variant = BtnVariant.Tonal)
            UpdateState.Checking -> SenButton("Проверить обновления", ui.onCheck, at, variant = BtnVariant.Tonal, enabled = false)
            else -> Unit
        }
        SwitchRow(
            ui.auto, "Обновлять автоматически", ui.onAuto,
            "Проверять несколько раз в день и заранее загружать новую версию, если интернет не мобильный. Перед установкой SenAWG спросит.",
        )
    }
}

/**
 * A capsule the width of the server bar, over it, while an update is on its way: what it is doing, a progress bar while it downloads
 * or installs, and a tap that does the next thing — install what is ready, fetch what was found or go on with a paused download,
 * or open «Обновления» (where the download is paused) meanwhile.
 * Nothing when there is nothing to say.
 */
@Composable
fun UpdatePill(state: UpdateState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shown = state is UpdateState.Available || state is UpdateState.Downloading || state is UpdateState.Paused ||
        state is UpdateState.Ready || state is UpdateState.Installing
    // What it said last stays on it while it leaves.
    var last by remember { mutableStateOf(state) }
    if (shown) last = state
    AnimatedVisibility(
        visible = shown,
        modifier = modifier.fillMaxWidth(),
        enter = fadeIn(tween(420, easing = EmphasizedDecelerate)) + expandVertically(tween(420, easing = EmphasizedDecelerate)),
        exit = fadeOut(tween(200, easing = EmphasizedAccelerate)) + shrinkVertically(tween(200, easing = EmphasizedAccelerate)),
    ) {
        val s = last
        val (text, side) = when (s) {
            is UpdateState.Available -> "Доступна SenAWG ${s.version}" to "Загрузить"
            is UpdateState.Downloading -> "Загружается SenAWG ${s.version}" to percent(s.received, s.total)
            is UpdateState.Paused -> "Загрузка SenAWG ${s.version} на паузе" to percent(s.received, s.total)
            is UpdateState.Ready -> "SenAWG ${s.version} загружена" to "Установить"
            is UpdateState.Installing -> "Устанавливается SenAWG ${s.version}" to null
            else -> "" to null
        }
        val action = s is UpdateState.Available || s is UpdateState.Ready
        Surface(
            Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(PillShape).clickable(role = Role.Button, onClick = onClick),
            shape = PillShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            // Text on the server bar's own left edge (20 dp in).
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (side != null) Text(
                        side,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        color = if (action) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
                // The default track is this very container colour: a shade of the text instead, so the part still to come shows.
                val track = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.16f)
                when (s) {
                    is UpdateState.Downloading -> LinearProgressIndicator(
                        progress = { if (s.total > 0) (s.received.toFloat() / s.total).coerceIn(0f, 1f) else 0f },
                        Modifier.fillMaxWidth(), trackColor = track,
                    )
                    is UpdateState.Paused -> LinearProgressIndicator(
                        progress = { if (s.total > 0) (s.received.toFloat() / s.total).coerceIn(0f, 1f) else 0f },
                        Modifier.fillMaxWidth(), trackColor = track,
                    )
                    is UpdateState.Installing -> LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = track)
                    else -> Unit
                }
            }
        }
    }
}

private fun percent(received: Long, total: Long) = "${if (total > 0) ((received * 100 + total / 2) / total).coerceIn(0, 100) else 0}%"
