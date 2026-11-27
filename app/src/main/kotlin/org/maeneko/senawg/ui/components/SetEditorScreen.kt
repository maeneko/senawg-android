package org.maeneko.senawg.ui.components

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.routing.RouteAction
import org.maeneko.senawg.data.MAX_PROFILE_NAME
import org.maeneko.senawg.ui.Entry
import org.maeneko.senawg.ui.SetFormState
import org.maeneko.senawg.ui.entryProblem
import org.maeneko.senawg.ui.listCountText
import org.maeneko.senawg.ui.listsOf
import org.maeneko.senawg.ui.parseEntry
import org.maeneko.senawg.ui.profileNameProblem
import org.maeneko.senawg.ui.readRoutingFile
import org.maeneko.senawg.ui.theme.SenDimens
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.screenMargin
import org.maeneko.senawg.ui.theme.sen

private val ACTION_TITLES = mapOf(
    RouteAction.PROXY to "Через VPN",
    RouteAction.DIRECT to "В обход VPN",
    RouteAction.BLOCK to "Блокировать",
)

/** The name a set's list is called in the texts of the screen. */
fun actionTitle(action: RouteAction): String = ACTION_TITLES.getValue(action)

/**
 * The whole screen of one set, over «Конфигурация»: the name, the three lists, a file to fill them from, and the footer
 * that saves it. It is a route of its own, not a dialog: the keyboard has to lift the buttons, not bury them.
 */
@Composable
fun SetEditorScreen(
    form: SetFormState,
    existingNames: List<String>,
    locked: Boolean,
    onClose: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val nameFocus = remember { FocusRequester() }
    val throughFocus = remember { FocusRequester() }
    val bypassFocus = remember { FocusRequester() }
    val blockFocus = remember { FocusRequester() }
    val focusOf = mapOf(RouteAction.PROXY to throughFocus, RouteAction.DIRECT to bypassFocus, RouteAction.BLOCK to blockFocus)

    // The keyboard on the first opening only: it comes up over the name, where the set starts.
    LaunchedEffect(Unit) {
        if (!form.focusedOnce) {
            form.focusedOnce = true
            nameFocus.requestFocus()
            keyboard?.show()
        } else {
            nameFocus.requestFocus()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val result = readRoutingFile(ctx, uri)) {
                is org.maeneko.senawg.ui.FileResult.Ok -> form.offerFile(org.maeneko.senawg.ui.LoadedFile(result.name, result.routing))
                is org.maeneko.senawg.ui.FileResult.Err -> form.fileError = result.message
            }
        }
    }

    fun add(action: RouteAction) {
        val entry = parseEntry(form.addText(action), action)
        val problem = entryProblem(entry, action, form.sites(action), form.apps(action), form.through, form.bypass, form.block)
        if (problem != null) {
            form.problem(action, problem)
            return
        }
        if (entry == Entry.Empty) return
        form.add(action, entry)
        form.problem(action, null)
    }

    /** Every field is emptied into its list first: a valid half-typed line must not be lost on «Сохранить». */
    fun save() {
        for (action in listOf(RouteAction.PROXY, RouteAction.DIRECT, RouteAction.BLOCK)) {
            val text = form.addText(action)
            if (text.isBlank()) continue
            val entry = parseEntry(text, action)
            val problem = entryProblem(entry, action, form.sites(action), form.apps(action), form.through, form.bypass, form.block)
            if (problem != null) {
                form.problem(action, problem)
                form.error = "Сначала исправьте запись в «${actionTitle(action)}»"
                focusOf.getValue(action).requestFocus()
                return
            }
            if (entry != Entry.Empty) form.add(action, entry)
        }
        val nameProblem = profileNameProblem(form.name, form.original, existingNames)
        if (nameProblem != null) {
            form.nameError = nameProblem
            form.error = null
            nameFocus.requestFocus()
            return
        }
        form.error = null
        keyboard?.hide()
        onSave()
    }

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            // [ ✕ 48 ] Новый набор
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp)
                    .padding(start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SenIconButton(SenIcon.Close, "Закрыть", onClose, enabled = !form.saving)
                Text(
                    if (form.original == null) "Новый набор" else "Изменить набор «${form.original}»",
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp).weight(1f),
                )
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = screenMargin(), vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(SenDimens.cardGap),
            ) {
                NameField(
                    form = form, enabled = !locked && !form.saving, focusRequester = nameFocus,
                    onBlur = { form.nameError = profileNameProblem(form.name, form.original, existingNames) },
                )
                form.preview?.let { file ->
                    FilePreviewCard(
                        file = file,
                        onKeep = { form.preview = null },
                        onReplace = { form.adopt(file) },
                    )
                }
                RuleListCard(
                    title = actionTitle(RouteAction.PROXY), action = RouteAction.PROXY,
                    sites = form.through.sites, apps = form.through.apps,
                    addText = form.addText(RouteAction.PROXY), addProblem = form.addError(RouteAction.PROXY),
                    enabled = !locked && !form.saving,
                    warn = { null },
                    onText = { form.type(RouteAction.PROXY, it) },
                    onAdd = { add(RouteAction.PROXY) },
                    onRemoveSite = { form.removeSite(RouteAction.PROXY, it) },
                    onRemoveApp = { form.removeApp(RouteAction.PROXY, it) },
                    onPickApps = { form.picking = RouteAction.PROXY },
                    rulesHint = if (form.rulesMode && form.listsEmpty) "В наборе правила по порядку. Списки их не показывают и не меняют." else null,
                    addFocus = throughFocus,
                )
                RuleListCard(
                    title = actionTitle(RouteAction.DIRECT), action = RouteAction.DIRECT,
                    sites = form.bypass.sites, apps = form.bypass.apps,
                    addText = form.addText(RouteAction.DIRECT), addProblem = form.addError(RouteAction.DIRECT),
                    enabled = !locked && !form.saving,
                    warn = { value -> if (form.through.sites.any { it.trim().equals(value, true) }) "уже есть в «Через VPN»: сработает он" else null },
                    onText = { form.type(RouteAction.DIRECT, it) },
                    onAdd = { add(RouteAction.DIRECT) },
                    onRemoveSite = { form.removeSite(RouteAction.DIRECT, it) },
                    onRemoveApp = { form.removeApp(RouteAction.DIRECT, it) },
                    onPickApps = { form.picking = RouteAction.DIRECT },
                    addFocus = bypassFocus,
                )
                RuleListCard(
                    title = actionTitle(RouteAction.BLOCK), action = RouteAction.BLOCK,
                    sites = form.block, apps = emptyList(),
                    addText = form.addText(RouteAction.BLOCK), addProblem = form.addError(RouteAction.BLOCK),
                    enabled = !locked && !form.saving,
                    warn = { value ->
                        when {
                            form.through.sites.any { it.trim().equals(value, true) } -> "уже есть в «Через VPN»: сработает он"
                            form.bypass.sites.any { it.trim().equals(value, true) } -> "уже есть в «В обход VPN»: сработает он"
                            else -> null
                        }
                    },
                    onText = { form.type(RouteAction.BLOCK, it) },
                    onAdd = { add(RouteAction.BLOCK) },
                    onRemoveSite = { form.removeSite(RouteAction.BLOCK, it) },
                    onRemoveApp = {},
                    onPickApps = {},
                    emptyHint = "Приложения здесь не блокируются",
                    addFocus = blockFocus,
                )
                // A refusal of the whole form — a bad entry, a name taken — stands under the lists it is about.
                form.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                FileLoadRow(enabled = !locked && !form.saving) {
                    try {
                        picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                    } catch (_: ActivityNotFoundException) {
                        form.fileError = "На телефоне нет приложения для выбора файлов"
                    }
                }
                form.fileError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.heightIn(min = 4.dp))
            }
            // Footer: the buttons ride above the keyboard, it never covers them.
            Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.sen.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(horizontal = screenMargin(), vertical = 12.dp)) {
                        SenButton(
                            "Отмена", onClose, Modifier.weight(1f),
                            variant = BtnVariant.Tonal, enabled = !form.saving,
                        )
                        Spacer(Modifier.width(8.dp))
                        SenButton(
                            if (form.saving) "Сохраняю…" else "Сохранить", { save() }, Modifier.weight(1f),
                            enabled = !form.saving,
                        )
                    }
                }
            }
        }
    }

    form.picking?.let { action ->
        AppPickerDialog(
            chosen = form.apps(action),
            onDone = { chosen ->
                chosen.filter { it !in form.apps(action) }.forEach { form.add(action, Entry.App(it)) }
                form.picking = null
            },
            onClose = { form.picking = null },
        )
    }
}

/** «Название набора», its counter, and the refusal right under the field it belongs to. */
@Composable
private fun NameField(form: SetFormState, enabled: Boolean, focusRequester: FocusRequester, onBlur: () -> Unit) {
    val counter = "${form.name.length}/$MAX_PROFILE_NAME"
    Column {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Название набора", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.weight(1f),
            )
            Text(
                counter, style = MaterialTheme.typography.labelSmall,
                // The count only starts to matter near the limit: before that it stays out of the way.
                color = MaterialTheme.sen.onSurfaceMuted.copy(alpha = if (form.name.length >= 30) 1f else 0.6f),
            )
        }
        SenTextField(
            form.name,
            {
                form.name = it.replace(Regex("[\\u0000-\\u001f\\u007f]"), " ").take(MAX_PROFILE_NAME)
                form.nameError = null
            },
            Modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged { if (!it.isFocused) onBlur() },
            placeholder = "Дом",
            error = form.nameError != null,
            readOnly = !enabled,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        form.nameError?.let {
            Text(
                it, Modifier.padding(start = 4.dp, top = 4.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** «Загрузить файл / Правила из .json»: the way to fill the lists from a file, tapped anywhere on the row. */
@Composable
private fun FileLoadRow(enabled: Boolean, onLoad: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onLoad) else Modifier)
                .padding(start = SenDimens.rowPadding, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Загрузить файл", style = MaterialTheme.typography.bodyMedium)
                Text("Правила из .json", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
            }
            SquareAction(SenIcon.Download, "Загрузить файл", onLoad, enabled = enabled)
        }
    }
}

/** What a loaded file holds, over the lists: keep them as they are, or take this file instead. */
@Composable
private fun FilePreviewCard(file: org.maeneko.senawg.ui.LoadedFile, onKeep: () -> Unit, onReplace: () -> Unit) {
    val lists = remember(file) { listsOf(file.routing) }
    val sites: (List<String>) -> Int = { list -> list.count { !it.trim().startsWith("#") } }
    Surface(
        shape = RoundedCornerShape(SenDimens.cardCorner),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Файл ${file.name ?: ""}".trim(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "Через VPN: ${listCountText(lists.through.sites, lists.through.apps)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
            )
            Text(
                "В обход VPN: ${listCountText(lists.bypass.sites, emptyList())}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
            )
            Text(
                if (sites(lists.block) == 0) "Блокировать: нет" else "Блокировать: ${listCountText(lists.block, emptyList())}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
            )
            // Stacked, not side by side: at 360dp neither «Оставить как есть» nor «Заменить списки» fits half a card
            // beside its neighbour, and a cut word on the one decision a loaded file asks for reads as a bug.
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SenButton("Оставить как есть", onKeep, variant = BtnVariant.Tonal, block = true)
                SenButton("Заменить списки", onReplace, block = true)
            }
        }
    }
}
