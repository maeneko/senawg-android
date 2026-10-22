package org.maeneko.senawg.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.ui.theme.sen

/** A dialog in the desktop's shape: the bright card, a title, the content, and the buttons — secondary first, the main action last. */
@Composable
fun SenDialog(title: String, onClose: () -> Unit, actions: @Composable () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(
            Modifier.padding(horizontal = 24.dp, vertical = 24.dp).widthIn(max = 480.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.sen.surfaceBright,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { actions() }
            }
        }
    }
}

/** A section of settings: a card with its title, an optional hint under it, then its controls. */
@Composable
fun SettingsGroup(title: String, hint: String? = null, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.material3.Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.sen.surfaceBright,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 12.dp))
            if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 12.dp))
            content()
        }
    }
}

/** One radio row: the label, and under it a muted line saying what it looks like. */
@Composable
fun Choice(selected: Boolean, label: String, onSelect: () -> Unit, hint: String? = null, mono: Boolean = false, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(MaterialTheme.shapes.small).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, modifier = Modifier.padding(end = 14.dp).size(20.dp), enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, fontFamily = if (mono) Mono else null)
        }
    }
}

/**
 * One item of a checklist: a green tick when it is done, an empty circle when it is not (or the system does not say), the label
 * and a muted line under it.
 */
@Composable
fun CheckRow(done: Boolean?, label: String, hint: String? = null, action: Pair<String, () -> Unit>? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { stateDescription = if (done == true) "сделано" else "не сделано" },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (done == true) {
            // As wide as the radio buttons beside it, so the text of every row in a group starts at the same place.
            Box(Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.sen.okBg), contentAlignment = Alignment.Center) {
                SenIconImage(SenIcon.Check, size = 14.dp, tint = MaterialTheme.sen.okFg)
            }
        } else {
            Box(Modifier.size(20.dp).border(2.dp, MaterialTheme.sen.outline, CircleShape))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (done == true) MaterialTheme.colorScheme.onSurface else MaterialTheme.sen.onSurfaceMuted)
            if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        // Where the thing is set: a square button on the right, named for what it opens — only while it is still to do.
        if (action != null && done != true) {
            androidx.compose.material3.Surface(
                onClick = action.second,
                modifier = Modifier.size(40.dp).semantics { contentDescription = action.first },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) { SenIconImage(SenIcon.Forward, size = 20.dp) }
            }
        }
    }
}

/** A switch with its label and hint: the switch first, as the desktop's `.choice` has it. */
@Composable
fun SwitchRow(checked: Boolean, label: String, onChange: (Boolean) -> Unit, hint: String? = null, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(MaterialTheme.shapes.small).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Switch(checked, onCheckedChange = null, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
    }
}

/** The desktop's pill-shaped segmented switch (a few labels, one chosen). */
@Composable
fun Segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, scrollable: Boolean = false, fill: Boolean = true, enabled: Boolean = true) {
    androidx.compose.material3.Surface(if (fill) modifier.fillMaxWidth() else modifier, shape = org.maeneko.senawg.ui.theme.PillShape, color = MaterialTheme.colorScheme.surfaceContainer) {
        // Many or long labels keep their own width and the row scrolls, as the desktop's tab bar does; a few share the width.
        val row = if (scrollable) Modifier.padding(3.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier.padding(3.dp)
        Row(row, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                androidx.compose.material3.Surface(
                    (if (scrollable || !fill) Modifier else Modifier.weight(1f)).heightIn(min = 32.dp).selectable(on, enabled = enabled, role = Role.Tab) { onSelect(i) },
                    shape = org.maeneko.senawg.ui.theme.PillShape,
                    color = if (on) MaterialTheme.sen.surfaceBright else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.sen.navText,
                ) {
                    Row(Modifier.padding(horizontal = if (scrollable || !fill) 14.dp else 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal), maxLines = 1)
                    }
                }
            }
        }
    }
}
