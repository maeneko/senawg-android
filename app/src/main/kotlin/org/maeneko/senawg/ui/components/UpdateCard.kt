package org.maeneko.senawg.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.core.format.formatAgo
import org.maeneko.senawg.core.format.formatBytes
import org.maeneko.senawg.core.settings.ByteUnits
import org.maeneko.senawg.core.update.UpdateState
import org.maeneko.senawg.ui.theme.sen

/** What the «Обновления» card needs from the screen: the state of the update, and what its buttons do. */
data class UpdateUi(
    val state: UpdateState,
    val nowMs: Long,
    val auto: Boolean,
    val onAuto: (Boolean) -> Unit,
    val onCheck: () -> Unit,
    val onDownload: () -> Unit,
    val onInstall: () -> Unit,
)

private enum class Look { Ok, New, Busy, Error }

private class Head(val icon: SenIcon?, val look: Look, val title: String)

private fun head(state: UpdateState, version: String): Head = when (state) {
    is UpdateState.Idle -> Head(SenIcon.Check, Look.Ok, "SenAWG $version — последняя версия")
    UpdateState.Checking -> Head(null, Look.Busy, "Проверяем обновления…")
    is UpdateState.Available -> Head(SenIcon.Down, Look.New, "Доступна SenAWG ${state.version}")
    is UpdateState.Downloading -> Head(SenIcon.Down, Look.Busy, "Загружается SenAWG ${state.version}")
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
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                if (h.icon == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = fg)
                else SenIconImage(h.icon, size = 20.dp, tint = fg)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(h.title, style = MaterialTheme.typography.titleSmall)
                val hint = when (state) {
                    is UpdateState.Idle -> when {
                        state.checkedAt == null -> if (ui.auto) "Ещё не проверялось" else "Автоматически не проверяется"
                        ui.nowMs - state.checkedAt < 60_000 -> "Обновлений нет — проверено только что"
                        else -> "Обновлений нет · проверено ${formatAgo(state.checkedAt / 1000, ui.nowMs)}"
                    }
                    UpdateState.Checking -> "Сейчас установлена $version"
                    is UpdateState.Available -> "Сейчас установлена $version. Загрузка — ${formatBytes(state.total, units)}, после неё спросим, когда установить."
                    is UpdateState.Downloading -> "${formatBytes(state.received, units)} из ${formatBytes(state.total, units)}"
                    is UpdateState.Ready -> "Сейчас установлена $version. Подпись проверена. Android спросит подтверждение; если VPN включён, он прервётся на несколько секунд и подключится снова сам." +
                        (state.message?.let { "\n$it" } ?: "")
                    is UpdateState.Installing -> "Подтвердите установку в окне Android."
                    is UpdateState.Failed -> state.message
                }
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
                if (state is UpdateState.Downloading) {
                    LinearProgressIndicator(progress = { if (state.total > 0) (state.received.toFloat() / state.total).coerceIn(0f, 1f) else 0f }, Modifier.fillMaxWidth())
                }
            }
        }
        // On the title's left edge, as the rest of the group: the group's own padding is 12 dp short of it.
        val at = Modifier.padding(horizontal = 12.dp)
        when (state) {
            is UpdateState.Available -> SenButton("Скачать обновление", ui.onDownload, at, icon = SenIcon.Down)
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
