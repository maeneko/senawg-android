package org.maeneko.senawg.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maeneko.senawg.ui.theme.sen

private data class InstalledApp(val label: String, val pkg: String)

/**
 * The launchable applications, searchable, with a box each: several can be chosen at once. Those [chosen] already come
 * ticked, and «Готово» gives the choice back (an application no longer installed stays in it).
 *
 * Shared by the routing editor and the sets of «Конфигурация»: the same list, the same search, the same answer.
 */
@Composable
fun AppPickerDialog(chosen: List<String>, onDone: (List<String>) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var query by remember { mutableStateOf("") }
    val picked = remember { chosen.toMutableStateList() }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.Default) {
            val pm = ctx.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcher, 0)
                .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .filter { it.pkg != ctx.packageName }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
    }
    val shown = apps?.filter { query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true) }
    SenDialog(
        title = "Приложения",
        onClose = onClose,
        actions = {
            SenButton("Отмена", onClose, variant = BtnVariant.Tonal)
            SenButton("Готово", { onDone(picked.toList()) })
        },
    ) {
        SenTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Поиск")
        when {
            shown == null -> Text("Загружаю список…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            shown.isEmpty() -> Text("Ничего не найдено", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            else -> LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
                items(shown, key = { it.pkg }) { app ->
                    val on = app.pkg in picked
                    Row(
                        Modifier.fillMaxWidth().animateItem().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                            .toggleable(on, role = Role.Checkbox) { if (it) picked += app.pkg else picked -= app.pkg }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(on, onCheckedChange = null)
                        Column(Modifier.weight(1f)) {
                            Text(app.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(app.pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, fontFamily = Mono, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
