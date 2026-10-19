package org.maeneko.senawg.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.ui.theme.sen

/** A dialog in the desktop's shape: a title, the content, and the buttons — secondary first, the main action last. */
@Composable
fun SenDialog(title: String, onClose: () -> Unit, actions: @Composable () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = content,
        confirmButton = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() } },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
    )
}

/** A section of settings: a title, an optional hint under it, then its controls. */
@Composable
fun SettingsGroup(title: String, hint: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
        content()
    }
}

/** One radio row: the label, and under it a muted line saying what it looks like. */
@Composable
fun Choice(selected: Boolean, label: String, onSelect: () -> Unit, hint: String? = null, mono: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, modifier = Modifier.padding(end = 12.dp).size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted, fontFamily = if (mono) Mono else null)
        }
    }
}

/** A switch with its label and hint. */
@Composable
fun SwitchRow(checked: Boolean, label: String, onChange: (Boolean) -> Unit, hint: String? = null) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        Switch(checked, onCheckedChange = null)
    }
}

/** The desktop's pill-shaped segmented switch (a few labels, one chosen). */
@Composable
fun Segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, scrollable: Boolean = false) {
    androidx.compose.material3.Surface(modifier.fillMaxWidth(), shape = org.maeneko.senawg.ui.theme.PillShape, color = MaterialTheme.colorScheme.surfaceContainer) {
        // Many or long labels keep their own width and the row scrolls, as the desktop's tab bar does; a few share the width.
        val row = if (scrollable) Modifier.padding(3.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier.padding(3.dp)
        Row(row, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                androidx.compose.material3.Surface(
                    (if (scrollable) Modifier else Modifier.weight(1f)).heightIn(min = 32.dp).selectable(on, role = Role.Tab) { onSelect(i) },
                    shape = org.maeneko.senawg.ui.theme.PillShape,
                    color = if (on) MaterialTheme.sen.surfaceBright else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.sen.navText,
                ) {
                    Row(Modifier.padding(horizontal = if (scrollable) 14.dp else 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal), maxLines = 1)
                    }
                }
            }
        }
    }
}
