package org.maeneko.senawg.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.core.routing.RouteAction
import org.maeneko.senawg.ui.listCountText
import org.maeneko.senawg.ui.theme.SenDimens
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

/** Entries a card shows before «Показать все». */
private const val ENTRIES_SHOWN = 5

private fun isNote(value: String) = value.trim().startsWith("#")

/**
 * One list of a set: its name and count over a card, the way to add on top of it (so a long list never pushes the field
 * away), then the entries — the sites with their notes in the person's order, the applications after them.
 */
@Composable
fun RuleListCard(
    title: String,
    action: RouteAction,
    sites: List<String>,
    apps: List<String>,
    addText: String,
    addProblem: String?,
    enabled: Boolean,
    warn: (String) -> String?,
    onText: (String) -> Unit,
    onAdd: () -> Unit,
    onRemoveSite: (String) -> Unit,
    onRemoveApp: (String) -> Unit,
    onPickApps: () -> Unit,
    rulesHint: String? = null,
    emptyHint: String? = null,
    addFocus: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    // «Блокировать» starts folded while it is empty: an unused third list must not take the room of the two that work.
    // Once there are entries it is opened anyway — a set that blocks something must show it.
    var open by rememberSaveable(action) { mutableStateOf(sites.isNotEmpty()) }
    val count = listCountText(sites, apps)
    var all by rememberSaveable(action) { mutableStateOf(false) }

    if (action == RouteAction.BLOCK && !open) {
        val turn by animateFloatAsState(0f, tween(SenMotion.Short4, easing = SenMotion.Emphasized), label = "block-chevron")
        Surface(
            shape = RoundedCornerShape(SenDimens.cardCorner),
            color = MaterialTheme.sen.surfaceBright,
            border = BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
            modifier = modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, role = Role.Button) { open = true }
                    .padding(horizontal = SenDimens.rowPadding, vertical = SenDimens.rowVPad)
                    .semantics { contentDescription = "Раскрыть «$title»"; stateDescription = count },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(count, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
                SenIconImage(SenIcon.Chevron, Modifier.padding(start = 8.dp).rotate(turn), size = 18.dp, tint = MaterialTheme.sen.onSurfaceMuted)
            }
        }
        return
    }

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = SenDimens.rowPadding, end = SenDimens.rowPadding, bottom = 6.dp)) {
            Text(
                title, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f).semantics { stateDescription = count },
            )
            Text(count, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        Surface(
            shape = RoundedCornerShape(SenDimens.cardCorner),
            color = MaterialTheme.sen.surfaceBright,
            border = BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
        ) {
            Column(Modifier.fillMaxWidth().animateContentSize(SenMotion.defaultSpatial()).padding(12.dp)) {
                RuleAddRow(
                    text = addText, problem = addProblem, action = action, enabled = enabled,
                    onText = onText, onAdd = onAdd, onPickApps = onPickApps, addFocus = addFocus,
                )
                if (rulesHint != null) Text(
                    rulesHint, Modifier.padding(top = 8.dp, start = 4.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted,
                )
                val total = sites.size + apps.size
                if (total > 0) {
                    HorizontalDivider(Modifier.padding(top = 12.dp), thickness = 1.dp, color = MaterialTheme.sen.outlineVariant)
                    val shownSites = if (all) sites else sites.take(ENTRIES_SHOWN)
                    val room = (ENTRIES_SHOWN - shownSites.size).coerceAtLeast(0)
                    val shownApps = if (all) apps else apps.take(room)
                    shownSites.forEach { value ->
                        val note = isNote(value)
                        RuleEntryRow(
                            primary = value,
                            note = note,
                            warn = if (note) null else warn(value),
                            removeLabel = if (note) "Убрать заметку" else "Убрать $value",
                            enabled = enabled,
                            onRemove = { onRemoveSite(value) },
                        )
                    }
                    shownApps.forEach { pkg ->
                        AppEntryRow(pkg, enabled) { onRemoveApp(pkg) }
                    }
                    if (total > ENTRIES_SHOWN) SenButton(
                        if (all) "Свернуть" else "Показать все ($total)", { all = !all },
                        variant = BtnVariant.Text, trailingIcon = if (all) SenIcon.Up else SenIcon.Down,
                    )
                } else if (emptyHint != null) {
                    Text(
                        emptyHint, Modifier.padding(start = 4.dp, top = 8.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted,
                    )
                }
            }
        }
    }
}

/** The field and its two ways to add: the «+», and the applications' list. A refusal stands under the field, small and red. */
@Composable
private fun RuleAddRow(
    text: String,
    problem: String?,
    action: RouteAction,
    enabled: Boolean,
    onText: (String) -> Unit,
    onAdd: () -> Unit,
    onPickApps: () -> Unit,
    addFocus: FocusRequester?,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SenTextField(
                text, onText, Modifier.weight(1f).then(if (addFocus != null) Modifier.focusRequester(addFocus) else Modifier),
                placeholder = "example.com",
                error = problem != null,
                readOnly = !enabled,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                // Done adds and keeps the keyboard: several sites are typed one after another.
                keyboardActions = KeyboardActions(onDone = { if (enabled) onAdd() }),
            )
            Spacer(Modifier.width(8.dp))
            SquareAction(
                SenIcon.Plus, "Добавить", onAdd,
                enabled = enabled && text.isNotBlank(),
            )
        }
        if (problem != null) Text(
            problem, Modifier.padding(start = 4.dp, top = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
        ) else if (text.trim().startsWith("#")) Text(
            "Строка с # — заметка, в правила не идёт",
            Modifier.padding(start = 4.dp, top = 4.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted,
        )
        if (action != RouteAction.BLOCK) SenButton(
            "Добавить приложение", onPickApps,
            modifier = Modifier.padding(top = 2.dp),
            variant = BtnVariant.Text, icon = SenIcon.Plus, enabled = enabled,
        )
    }
}

/** One site or one note: one line, the note muted; a repeat in another list says which one decides, under it. */
@Composable
private fun RuleEntryRow(primary: String, note: Boolean, warn: String?, removeLabel: String, enabled: Boolean, onRemove: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                primary, style = MaterialTheme.typography.bodyMedium,
                color = if (note) MaterialTheme.sen.onSurfaceMuted else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            SquareAction(SenIcon.Close, removeLabel, onRemove, style = SquareStyle.Tonal, enabled = enabled)
        }
        if (warn != null) Text(
            warn, Modifier.padding(start = 4.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
        )
    }
}

/** One application: its name, its package in mono, and the quiet word that it is no longer installed. */
@Composable
private fun AppEntryRow(pkg: String, enabled: Boolean, onRemove: () -> Unit) {
    val pm = LocalContext.current.packageManager
    val label = remember(pkg) { runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label ?: pkg, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (label != null) Text(
                pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted,
                fontFamily = Mono, maxLines = 1,
            ) else Text("не установлено", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        SquareAction(SenIcon.Close, "Убрать $pkg", onRemove, style = SquareStyle.Tonal, enabled = enabled)
    }
}
