package org.maeneko.senawg.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.core.routing.RoutingSummary
import org.maeneko.senawg.ui.splitChip
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

/**
 * What the rules do now, under the ring; a tap opens the editor. A set in force says its name — «Набор: Дом» — and the
 * name alone is cut at the end, so the pill keeps saying where the rules came from however long it is.
 */
@Composable
fun RoutingChip(summary: RoutingSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tint = if (summary.on) MaterialTheme.colorScheme.primary else MaterialTheme.sen.onSurfaceMuted
    Surface(
        modifier.widthIn(max = 280.dp).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Маршрутизация: ${summary.text}" },
        shape = PillShape,
        color = Color.Transparent,
        contentColor = tint,
        border = BorderStroke(1.dp, if (summary.on) MaterialTheme.colorScheme.primary else MaterialTheme.sen.outlineVariant),
    ) {
        Row(
            Modifier.heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SenIconImage(SenIcon.Shield, size = 16.dp, tint = tint)
            AnimatedContent(
                summary.text,
                // The pill's width follows the text: the change is a fade-through, so a new name does not pop in.
                transitionSpec = {
                    (fadeIn(SenMotion.fadeThroughIn()) togetherWith fadeOut(SenMotion.fadeThroughOut())) using
                        SizeTransform(clip = false) { _, _ -> SenMotion.fadeThroughIn() }
                },
                label = "routing-chip",
            ) { text ->
                val (prefix, name) = splitChip(text)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(prefix, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (name != null) Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}
