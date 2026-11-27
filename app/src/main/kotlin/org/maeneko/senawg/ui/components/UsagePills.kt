package org.maeneko.senawg.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.core.format.formatBytes
import org.maeneko.senawg.core.format.formatStopwatch
import org.maeneko.senawg.core.format.formatUptimeSpoken
import org.maeneko.senawg.core.settings.TrafficView
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.tunnel.TunnelState
import org.maeneko.senawg.core.tunnel.TunnelStatus
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

/**
 * One fact under the ring: the glyph it may lead with, the few characters it shows, and the sentence a screen reader
 * says instead — «1:47:14» read digit by digit is noise.
 */
data class UsagePill(val icon: SenIcon?, val text: String, val description: String)

/**
 * The age of the connection and the traffic it has carried since it came up, in the form chosen in Настройки. The
 * stopwatch leads; traffic follows in one pill (скачано и отправлено) or two (вниз и вверх), as on the desktop.
 *
 * Null while the tunnel is down or still coming up, and null while there are no counters to read: the desktop asks
 * for the same two things. A missing [TunnelState.since] costs only the stopwatch — the traffic is still shown —
 * and hiding the traffic costs only its pills, so either one alone is enough to fill the line.
 */
fun usagePills(state: TunnelState, ui: UiSettings, nowMs: Long): List<UsagePill>? {
    if (state.status != TunnelStatus.UP) return null
    val stats = state.stats ?: return null
    val pills = ArrayList<UsagePill>(3)
    state.since?.let { since ->
        pills += UsagePill(SenIcon.Clock, formatStopwatch(since, nowMs), "Время подключения: ${formatUptimeSpoken(since, nowMs)}")
    }
    when (ui.traffic) {
        TrafficView.TOTAL -> {
            val total = formatBytes(stats.rxBytes + stats.txBytes, ui.units)
            pills += UsagePill(null, total, "Скачано и отправлено с момента подключения: $total")
        }
        TrafficView.SPLIT -> {
            val down = formatBytes(stats.rxBytes, ui.units)
            val up = formatBytes(stats.txBytes, ui.units)
            pills += UsagePill(null, "↓ $down", "Скачано: $down")
            pills += UsagePill(null, "↑ $up", "Отправлено: $up")
        }
        TrafficView.HIDDEN -> Unit
    }
    // Nothing to say — a hidden traffic with no stopwatch — leaves the line closed instead of an empty gap.
    return pills.ifEmpty { null }
}

/**
 * The pills above the server bar, on its own left edge: quiet and square-cornered rather than capsules, so the ring
 * stays the one thing that shouts and the bar keeps its ground. They rise in while a tunnel comes up and leave with it.
 */
@Composable
fun UsagePills(pills: List<UsagePill>?, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf<List<UsagePill>>(emptyList()) }
    if (pills != null) last = pills
    AnimatedVisibility(
        visible = pills != null,
        enter = fadeIn(SenMotion.fastEffects()) + expandVertically(SenMotion.defaultSpatial()),
        exit = fadeOut(SenMotion.fastEffects()) + shrinkVertically(SenMotion.fastSpatial()),
        modifier = modifier,
    ) {
        // 8 dp apart, the desktop's own gap: three pills still fit one 360 dp screen with room to spare.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            last.forEach { UsagePillBody(it) }
        }
    }
}

@Composable
private fun UsagePillBody(pill: UsagePill) {
    val sen = MaterialTheme.sen
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = sen.neutralBg,
        contentColor = sen.neutralFg,
        modifier = Modifier.clearAndSetSemantics { contentDescription = pill.description },
    ) {
        Row(
            Modifier.height(28.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            pill.icon?.let { SenIconImage(it, size = 14.dp, tint = sen.neutralFg) }
            Text(pill.text, style = MaterialTheme.typography.labelSmall, fontFamily = Mono, maxLines = 1)
        }
    }
}
