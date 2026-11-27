package org.maeneko.senawg.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

/** «активен» on the set whose rules are in force: the fill is `primary` so it reads on the row's own `primaryContainer`. */
@Composable
fun SetActiveChip() {
    Surface(shape = PillShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
        Text(
            "активен", Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall, maxLines = 1,
        )
    }
}

/**
 * The ends of a run of rows: the outer corners are the card's own, the seams inside stay square, so a stack reads as
 * one card cut into rows — the same shape the server list gives its block.
 */
fun setSegmentShape(index: Int, count: Int): Shape = when {
    count <= 1 -> RoundedCornerShape(16.dp)
    index == 0 -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    index == count - 1 -> RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
    else -> androidx.compose.ui.graphics.RectangleShape
}

/** The quiet name of the run above the card, as the server list writes «мастер-ключ …»: these are saved rules. */
@Composable
fun SetsGroupHead(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("правила", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
    }
}

/**
 * One row of «Наборы», in the server list's own dress: the round mark, the name with the line under it, and the two
 * compact actions — a tap puts the row in force at once (another tap undoes it), the active row is filled and does
 * nothing on a tap.
 *
 * [onEdit] and [onDelete] are null for «По умолчанию»: the rules in force have no name of their own to change and
 * nothing to delete, so the row shows neither pencil nor bin. Such a row is still only read while [enabled] is false.
 */
@Composable
fun SetRow(
    name: String,
    subtitle: String,
    active: Boolean,
    enabled: Boolean,
    onApply: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    icon: SenIcon,
    applyLabel: String = "Применить набор «$name»",
    shape: Shape = RoundedCornerShape(16.dp),
) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (active) scheme.onPrimaryContainer else scheme.onSurface
    val tap = if (active || !enabled) Modifier else Modifier.clickable(role = Role.Button, onClick = onApply)
    Surface(
        shape = shape,
        color = if (active) scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = ink,
        modifier = Modifier.fillMaxWidth().then(tap)
            .semantics {
                contentDescription = applyLabel
                if (active) stateDescription = "выбран"
            },
    ) {
        Row(
            // The server row's own rhythm: 10dp of air, the 40dp mark, 12dp to the text, and the actions on the right
            // with no tile of their own — the card's edge is the last thing the eye meets.
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(if (active) ink.copy(alpha = 0.14f) else scheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                SenIconImage(icon, size = 22.dp, tint = if (active) ink else MaterialTheme.sen.onSurfaceMuted)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    AnimatedVisibility(
                        active,
                        enter = fadeIn(SenMotion.fastEffects()) + scaleIn(SenMotion.fastSpatial(), initialScale = 0.9f),
                        exit = fadeOut(SenMotion.fastEffects()),
                    ) {
                        Row {
                            Spacer(Modifier.width(8.dp))
                            SetActiveChip()
                        }
                    }
                }
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) ink.copy(alpha = 0.8f) else MaterialTheme.sen.onSurfaceMuted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (onEdit != null) RowAction(
                SenIcon.Pencil, "Изменить набор «$name»", onEdit, enabled,
                tint = if (active) ink.copy(alpha = 0.8f) else MaterialTheme.sen.onSurfaceMuted,
            )
            if (onDelete != null) RowAction(SenIcon.Trash, "Удалить набор «$name»", onDelete, enabled, danger = true)
        }
    }
}

/** An action at a row's edge: a bare glyph on a 40dp target, as the server rows keep their bin. */
@Composable
private fun RowAction(
    icon: SenIcon,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    danger: Boolean = false,
    tint: Color = MaterialTheme.sen.onSurfaceMuted,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(40.dp).semantics { contentDescription = label },
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = if (danger) MaterialTheme.sen.dangerText else tint,
            disabledContentColor = (if (danger) MaterialTheme.sen.dangerText else tint).copy(alpha = 0.38f),
        ),
    ) {
        SenIconImage(icon, size = 20.dp, tint = if (enabled) (if (danger) MaterialTheme.sen.dangerText else tint) else tint.copy(alpha = 0.38f))
    }
}

/** Nothing saved yet: the quiet line under the card, where the sets of a longer list would begin. */
@Composable
fun SetsEmpty() {
    Text(
        "Наборов пока нет. Создайте первый из текущих правил.",
        Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp), color = MaterialTheme.sen.onSurfaceMuted,
    )
}

/**
 * The quiet note under the list: what just happened, for two and a half seconds. Not a snackbar — the route covers the
 * application's own, and the note belongs where the person is looking.
 */
@Composable
fun NoteLine(text: String?) {
    AnimatedVisibility(
        text != null,
        enter = fadeIn(SenMotion.fastEffects()),
        exit = fadeOut(androidx.compose.animation.core.tween(SenMotion.Short3)),
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            SenIconImage(SenIcon.Check, size = 16.dp, tint = MaterialTheme.sen.okDot)
            Text(
                text.orEmpty(), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.sen.onSurfaceMuted, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
