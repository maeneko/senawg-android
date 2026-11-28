package org.maeneko.senawg.ui.components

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
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.core.config.Tunnel
import androidx.compose.runtime.key
import org.maeneko.senawg.core.ma7.Tone
import org.maeneko.senawg.core.ma7.AppView
import org.maeneko.senawg.core.ma7.AppNotice
import org.maeneko.senawg.core.config.detectAwgVersion
import org.maeneko.senawg.core.format.endpointHost
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

val Mono = FontFamily.Monospace

/** «Legacy (1.5)», «AmneziaWG 2.0» …: plain muted text, as on the desktop. */
@Composable
fun VersionText(tunnel: Tunnel, tint: Color = MaterialTheme.sen.onSurfaceMuted) {
    Text(detectAwgVersion(tunnel.awg).label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
}

/**
 * `host · version [· ping]`, the second line of a server: 12 sp, the address in mono. [versionFirst] reads the
 * pair the other way round — the modern server list says the version first and the address second, as on the desktop.
 */
@Composable
fun ServerSubline(tunnel: Tunnel, ping: String? = null, tint: Color = MaterialTheme.sen.onSurfaceMuted, versionFirst: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (versionFirst) {
            VersionText(tunnel, tint)
            Text("·", color = tint, style = MaterialTheme.typography.labelSmall)
        }
        Text(endpointHost(tunnel.endpoint), color = tint, style = MaterialTheme.typography.labelSmall, fontFamily = Mono, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (!versionFirst) {
            Text("·", color = tint, style = MaterialTheme.typography.labelSmall)
            VersionText(tunnel, tint)
        }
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
    val turn by animateFloatAsState(if (expanded) 180f else 0f, tween(SenMotion.Medium2, easing = SenMotion.Emphasized), label = "chevron")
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

/**
 * The glyph in a box exactly as tall as the first line of [style]. The row keeps its top alignment — right for a notice
 * that runs on — while a one-line card puts the icon and the words on one midline instead of the icon sitting lower.
 */
@Composable
private fun LineGlyph(icon: SenIcon, style: TextStyle, tint: Color = LocalContentColor.current) {
    val line = with(LocalDensity.current) {
        val height = style.lineHeight
        if (height.value.isNaN()) (style.fontSize * 1.25f).toDp() else height.toDp()
    }
    Box(Modifier.size(20.dp, line), contentAlignment = Alignment.Center) {
        SenIconImage(icon, size = 20.dp, tint = tint)
    }
}

/** A message above the ring: something is wrong but the tunnel is still there. */
@Composable
fun Notice(
    text: String,
    error: Boolean = false,
    modifier: Modifier = Modifier,
    action: Pair<String, () -> Unit>? = null,
    actionIcon: SenIcon? = null,
) {
    // A plate that acts is one line, as the desktop draws it: the words take the width and the square button sits on the
    // right edge, level with them. A plate with a long button under the text would double its height on the main screen.
    val inline = action != null && actionIcon != null
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = if (inline) 8.dp else 16.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = if (inline) Alignment.CenterVertically else Alignment.Top,
        ) {
            if (!inline) LineGlyph(SenIcon.Alert, MaterialTheme.typography.bodySmall)
            if (inline) {
                Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                // The button keeps the desktop's own square: the secondary container on the tertiary one, so it reads
                // as a button on the plate and not as one more glyph of the text.
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    SenIconButton(
                        actionIcon!!, action.first, action.second,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            } else {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text, style = MaterialTheme.typography.bodySmall)
                    if (action != null) SenButton(action.first, action.second, variant = BtnVariant.Tonal)
                }
            }
        }
    }
}

/** A notification with a title and its story, closable when it may be: «Мастер-ключ отозван», «Подписка заканчивается». */
@Composable
fun NoticeCard(notice: AppNotice, onClose: () -> Unit, onAction: ((AppView) -> Unit)?, modifier: Modifier = Modifier) {
    val (bg, fg) = when (notice.tone) {
        Tone.ERROR -> MaterialTheme.sen.errorBg to MaterialTheme.sen.errorFg
        Tone.WARN -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        Tone.SUCCESS -> MaterialTheme.sen.okBg to MaterialTheme.sen.okFg
        Tone.INFO -> MaterialTheme.sen.neutralBg to MaterialTheme.sen.neutralFg
    }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = bg, contentColor = fg) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = if (notice.dismissible) 4.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            LineGlyph(if (notice.tone == Tone.SUCCESS) SenIcon.Check else if (notice.tone == Tone.INFO) SenIcon.Info else SenIcon.Alert, MaterialTheme.typography.labelLarge)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(notice.title, style = MaterialTheme.typography.labelLarge)
                if (!notice.text.isNullOrEmpty()) Text(notice.text, style = MaterialTheme.typography.bodySmall)
                val action = notice.action
                if (action != null && onAction != null) SenButton(action.label, { onAction(action.view) }, Modifier.padding(top = 6.dp), variant = BtnVariant.Tonal)
            }
            if (notice.dismissible) SenIconButton(SenIcon.Close, "Закрыть уведомление", onClose, Modifier.offset(y = (-6).dp))
        }
    }
}

/** The notices over the main screen: the first in full, the rest behind «Ещё N» so a pile of them never pushes the ring away. */
@Composable
fun NoticeList(notices: List<AppNotice>, onDismiss: (String) -> Unit, onAction: ((AppView) -> Unit)?) {
    var all by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val shown = if (all) notices else notices.take(1)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { key(it.id) { NoticeCard(it, { onDismiss(it.id) }, onAction) } }
        if (notices.size > 1) {
            SenButton(if (all) "Свернуть" else "Ещё ${notices.size - 1}", { all = !all }, variant = BtnVariant.Text)
        }
    }
}
