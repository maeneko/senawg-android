package org.maeneko.senawg.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maeneko.senawg.ui.theme.screenMargin
import org.maeneko.senawg.core.format.pluralEntries
import org.maeneko.senawg.core.log.LogEntry
import org.maeneko.senawg.core.log.LogFilter
import org.maeneko.senawg.core.log.LogLevel
import org.maeneko.senawg.core.log.LogSource
import org.maeneko.senawg.core.log.collapseRepeats
import org.maeneko.senawg.core.log.filterLogs
import org.maeneko.senawg.core.log.formatEntries
import org.maeneko.senawg.core.log.formatTime
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.Mono
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.components.Segmented
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.sen

private val FILTERS = listOf(LogFilter.ALL to "Все", LogFilter.APP to "Приложение", LogFilter.TUNNEL to "Туннель")

/** The journal: a source filter, a count, copy and clear, and the lines in a panel that follows the newest. */
@Composable
fun LogsPanel(entries: List<LogEntry>, onClear: () -> Unit, modifier: Modifier = Modifier, onReport: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var filter by rememberSaveable { mutableStateOf(LogFilter.ALL) }
    var copied by remember { mutableStateOf(false) }
    val rows = remember(entries, filter) { filterLogs(entries, filter) }
    val runs = remember(rows) { collapseRepeats(rows) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Following the newest line while the view is at the bottom; scrolling up stops it.
    val atBottom by remember { derivedStateOf { !list.canScrollForward } }
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(atBottom) { if (list.isScrollInProgress || !atBottom) follow = atBottom else follow = true }
    LaunchedEffect(runs.size, filter) { if (follow && runs.isNotEmpty()) list.scrollToItem(runs.lastIndex) }
    LaunchedEffect(copied) { if (copied) { delay(1500); copied = false } }

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Segmented(FILTERS.map { it.second }, FILTERS.indexOfFirst { it.first == filter }, onSelect = { follow = true; filter = FILTERS[it].first }, fill = false)
            Text(pluralEntries(rows.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        // As the desktop's narrow window has them: «Репорт» and «Копировать» share the row, the bin at its end.
        // «Репорт» keeps its own width and the copy takes the rest: an even split at 360dp leaves the longer word
        // «Копировать» a few dp short of its pill.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onReport != null) SenButton("Репорт", onReport, variant = BtnVariant.Tonal, icon = SenIcon.Up)
            SenButton(
                if (copied) "Скопировано" else "Копировать",
                {
                    val cm = ctx.getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText("SenAWG", formatEntries(rows)))
                    copied = true
                },
                variant = BtnVariant.Tonal, icon = if (copied) SenIcon.Check else SenIcon.Copy, enabled = rows.isNotEmpty(), modifier = Modifier.weight(1f),
            )
            SenIconButton(SenIcon.Trash, "Очистить журнал", onClear, danger = true, enabled = entries.isNotEmpty())
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Surface(
                Modifier.fillMaxSize().border(1.dp, MaterialTheme.sen.outlineVariant, MaterialTheme.shapes.small),
                shape = MaterialTheme.shapes.small, color = MaterialTheme.sen.surfaceBright,
            ) {
                if (runs.isEmpty()) {
                    Text(
                        "Журнал пуст. Здесь появятся события приложения и вывод amneziawg-go.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(16.dp),
                    )
                } else {
                    LazyColumn(state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = screenMargin(), vertical = 12.dp)) {
                        items(runs.size, key = { runs[it].entry.id }) { LogLine(runs[it].entry, runs[it].count) }
                    }
                }
            }
            if (!atBottom && runs.isNotEmpty()) {
                SenButton(
                    "К последним", { follow = true; scope.launch { list.scrollToItem(runs.lastIndex) } },
                    variant = BtnVariant.Tonal, icon = SenIcon.Down, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun LogLine(e: LogEntry, count: Int) {
    val color = when (e.level) {
        LogLevel.DEBUG -> MaterialTheme.sen.onSurfaceMuted
        LogLevel.INFO -> MaterialTheme.colorScheme.onSurface
        LogLevel.WARN -> MaterialTheme.colorScheme.onTertiaryContainer
        LogLevel.ERROR -> MaterialTheme.colorScheme.error
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // The source is a thin bar left of the time instead of a repeated word on every line.
        Box(
            Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp))
                .background(if (e.source == LogSource.APP) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.sen.outline),
        )
        Column(Modifier.weight(1f)) {
            Text(formatTime(e.ts), style = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 19.sp), color = MaterialTheme.sen.onSurfaceMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (e.level == LogLevel.WARN || e.level == LogLevel.ERROR) {
                    val bg = if (e.level == LogLevel.ERROR) MaterialTheme.sen.errorBg else MaterialTheme.colorScheme.tertiaryContainer
                    val fg = if (e.level == LogLevel.ERROR) MaterialTheme.sen.errorFg else MaterialTheme.colorScheme.onTertiaryContainer
                    Text(if (e.level == LogLevel.ERROR) "error" else "warn", style = TextStyle(fontFamily = Mono, fontSize = 12.sp), color = fg, modifier = Modifier.clip(PillShape).background(bg).padding(horizontal = 8.dp))
                }
                Text(
                    buildString { append(e.message); if (count > 1) append("  ×$count") },
                    style = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 19.sp), color = color, modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
