package org.maeneko.senawg.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.detectAwgVersion
import org.maeneko.senawg.core.format.endpointHost
import org.maeneko.senawg.ui.theme.sen

/** Emphasized decelerate / accelerate / standard: the MD3 curves of design.md. */
val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
val StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

val Mono = FontFamily.Monospace

/** «Legacy (1.5)», «AmneziaWG 2.0» …: plain muted text, as on the desktop. */
@Composable
fun VersionText(tunnel: Tunnel, tint: Color = MaterialTheme.sen.onSurfaceMuted) {
    Text(detectAwgVersion(tunnel.awg).label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
}

/** `host · version [· ping]`, the second line of a server: 12 sp, the address in mono. */
@Composable
fun ServerSubline(tunnel: Tunnel, ping: String? = null, tint: Color = MaterialTheme.sen.onSurfaceMuted) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(endpointHost(tunnel.endpoint), color = tint, style = MaterialTheme.typography.labelSmall, fontFamily = Mono, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Text("·", color = tint, style = MaterialTheme.typography.labelSmall)
        VersionText(tunnel, tint)
        if (ping != null) {
            Text("·", color = tint, style = MaterialTheme.typography.labelSmall)
            Text(ping, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

/**
 * Current server above the navigation bar; opens and closes the server list. Like the desktop's: the text has the
 * room the two buttons stand in on its right, the ping button left of the arrow.
 */
@Composable
fun ServerBar(tunnel: Tunnel, expanded: Boolean, ping: String?, canPing: Boolean, onToggle: () -> Unit, onPing: () -> Unit, modifier: Modifier = Modifier) {
    val turn by animateFloatAsState(if (expanded) 180f else 0f, tween(280, easing = StandardEasing), label = "chevron")
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.sen.surfaceBright,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
    ) {
        Box {
            Column(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onToggle).padding(start = 20.dp, top = 10.dp, bottom = 10.dp, end = 92.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Text(tunnel.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ServerSubline(tunnel, ping)
            }
            SenIconImage(SenIcon.Chevron, Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).rotate(turn), size = 22.dp, tint = MaterialTheme.sen.onSurfaceMuted)
            SenIconButton(
                SenIcon.Pulse, if (canPing) "Проверить задержку" else "Задержку можно проверить, когда VPN подключён", onPing,
                enabled = canPing, tint = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 50.dp).size(36.dp),
            )
        }
    }
}

/** A line of small muted facts that rises in when there is something to say; its slot never changes height. */
@Composable
fun UsageLine(items: List<String>?, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf<List<String>>(emptyList()) }
    if (items != null) last = items
    Box(modifier.heightIn(min = 22.dp).padding(horizontal = 20.dp)) {
        AnimatedVisibility(
            visible = items != null,
            enter = fadeIn(tween(420, easing = EmphasizedDecelerate)) + expandVertically(tween(420, easing = EmphasizedDecelerate)),
            exit = fadeOut(tween(200, easing = EmphasizedAccelerate)) + shrinkVertically(tween(200, easing = EmphasizedAccelerate)),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                last.forEach { Text(it, color = MaterialTheme.sen.onSurfaceMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
            }
        }
    }
}

/** A message above the ring: something is wrong but the tunnel is still there. */
@Composable
fun Notice(text: String, error: Boolean = false, modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null) {
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            SenIconImage(SenIcon.Alert, Modifier.padding(top = 1.dp), size = 20.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, style = MaterialTheme.typography.bodySmall)
                if (action != null) SenButton(action.first, action.second, variant = BtnVariant.Tonal)
            }
        }
    }
}

/** A notification with a title and its story, closable: «Мастер-ключ отозван». */
@Composable
fun NoticeCard(title: String, text: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            SenIconImage(SenIcon.Alert, Modifier.padding(top = 1.dp), size = 20.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodySmall)
            }
            SenIconButton(SenIcon.Close, "Закрыть уведомление", onClose, Modifier.offset(y = (-6).dp))
        }
    }
}
