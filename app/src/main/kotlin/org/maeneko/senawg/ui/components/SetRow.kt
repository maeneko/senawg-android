package org.maeneko.senawg.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.core.format.formatDate
import org.maeneko.senawg.data.RoutingProfile
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.SenDimens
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
 * One set: its name, when it was saved, the chip while it is in force, the pencil and the bin. A tap on the card puts the
 * set in force at once — no question: another tap undoes it. The active card is filled and does nothing on a tap.
 */
@Composable
fun SetRow(
    profile: RoutingProfile,
    active: Boolean,
    enabled: Boolean,
    onApply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val tap = if (active || !enabled) Modifier else Modifier.clickable(role = Role.Button, onClick = onApply)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).then(tap)
            .semantics {
                contentDescription = "Применить набор «${profile.name}»"
                if (active) stateDescription = "выбран"
            },
    ) {
        Row(
            // The two squares keep the card's own 12dp of air on the right, so the 48dp tile never sits in the
            // card's rounded corner; 8dp between them and 8dp to the text is the whole rhythm of this edge.
            Modifier.fillMaxWidth().padding(
                start = SenDimens.rowPadding, top = SenDimens.rowVPad, bottom = SenDimens.rowVPad, end = SenDimens.rowVPad,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        profile.name, style = MaterialTheme.typography.titleSmall,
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
                    "сохранён ${formatDate(profile.savedAt)}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted,
                    maxLines = 1, modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            SquareAction(SenIcon.Pencil, "Изменить набор «${profile.name}»", onEdit, style = SquareStyle.Tonal, enabled = enabled)
            Spacer(Modifier.width(8.dp))
            SquareAction(SenIcon.Trash, "Удалить набор «${profile.name}»", onDelete, style = SquareStyle.Danger, enabled = enabled)
        }
    }
}

/** Nothing saved yet: two quiet lines where the cards would be, and the footer's button for the only action there is. */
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
