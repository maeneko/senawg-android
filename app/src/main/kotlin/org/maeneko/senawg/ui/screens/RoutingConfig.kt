package org.maeneko.senawg.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.data.ProfileResult
import org.maeneko.senawg.data.RoutingProfile
import org.maeneko.senawg.ui.ConfigTab
import org.maeneko.senawg.ui.JsonResult
import org.maeneko.senawg.ui.RoutingConfigState
import org.maeneko.senawg.ui.SetFormState
import org.maeneko.senawg.ui.components.ActionTileBar
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.DirtyPill
import org.maeneko.senawg.ui.components.ErrorText
import org.maeneko.senawg.ui.components.JsonEditor
import org.maeneko.senawg.ui.components.NoteLine
import org.maeneko.senawg.ui.components.Notice
import org.maeneko.senawg.ui.components.ProblemCard
import org.maeneko.senawg.ui.components.Segmented
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenDialog
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.components.SenIconImage
import org.maeneko.senawg.ui.components.SetEditorScreen
import org.maeneko.senawg.ui.components.SetRow
import org.maeneko.senawg.ui.components.SetsEmpty
import org.maeneko.senawg.ui.components.SetsGroupHead
import org.maeneko.senawg.ui.components.setSegmentShape
import org.maeneko.senawg.ui.components.copyToClipboard
import org.maeneko.senawg.ui.displayName
import org.maeneko.senawg.ui.editSetForm
import org.maeneko.senawg.ui.exportName
import org.maeneko.senawg.ui.importedSetForm
import org.maeneko.senawg.ui.importedSetName
import org.maeneko.senawg.ui.newSetForm
import org.maeneko.senawg.ui.parseRoutingJson
import org.maeneko.senawg.ui.readRoutingFile
import org.maeneko.senawg.ui.routingJsonText
import org.maeneko.senawg.ui.routingRows
import org.maeneko.senawg.ui.rulesUnreadNotice
import org.maeneko.senawg.ui.theme.SenDimens
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.screenMargin
import org.maeneko.senawg.ui.theme.sen
import org.maeneko.senawg.ui.writeRoutingFile

/**
 * What the picker offers for a routing file: `.json` as JSON, as text, or as the unknown binary some file managers call
 * it — a routing file is small, and the reader decides whether it is one.
 */
private val ROUTING_FILE_MIMES = arrayOf("application/json", "text/plain", "application/octet-stream")

/**
 * «Конфигурация»: the named sets of routing rules and the JSON of the rules themselves, over the sheet that opened it.
 * A route of its own — opaque, full screen, with the keyboard lifting its footer — because neither a long form nor a
 * JSON editor can live in a sheet's height. While the VPN is on it is only looked at: a change would need a new
 * connection, so the route is read-only as one piece.
 */
@Composable
fun RoutingConfigScreen(
    settings: UiSettings,
    profiles: List<RoutingProfile>,
    locked: Boolean,
    rulesUnread: Boolean,
    state: RoutingConfigState,
    onClose: () -> Unit,
    onApplyProfile: (RoutingProfile) -> Unit,
    onApplyDefault: () -> Unit,
    onDeleteProfile: (String) -> ProfileResult,
    onSaveForm: (SetFormState) -> ProfileResult,
    onApplyRouting: (RoutingSettings) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = settings.activeRoutingSet
    val jsonFocus = remember { androidx.compose.ui.focus.FocusRequester() }

    // The notes are quiet and short-lived: two and a half seconds, then the list is as it was.
    LaunchedEffect(state.note) {
        if (state.note != null) {
            delay(2500)
            state.note = null
        }
    }

    fun closeForm() {
        val form = state.form ?: return
        if (form.dirty) {
            state.askDiscard("В наборе есть изменения, которые ещё не сохранены. Если закрыть, они пропадут.") { state.form = null }
        } else {
            state.form = null
        }
    }

    fun back() {
        when {
            state.form != null -> closeForm()
            state.jsonDirty -> state.askDiscard("В редакторе есть изменения, которые ещё не применены. Если продолжить, они пропадут.") {
                state.loadDraft(routingJsonText(settings.routing))
                onClose()
            }
            else -> onClose()
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val written = writeRoutingFile(ctx, uri, settings.routing)
            state.note = if (!written) "Не удалось записать файл" else "Сохранено в ${displayName(ctx, uri) ?: exportName()}"
        }
    }

    fun applyLoaded(routing: RoutingSettings, note: String) {
        onApplyRouting(routing)
        state.applied(routing)
        state.note = note
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val result = readRoutingFile(ctx, uri)) {
                is org.maeneko.senawg.ui.FileResult.Ok ->
                    state.ifJsonClean { applyLoaded(result.routing, "Импортировано и применено") }
                is org.maeneko.senawg.ui.FileResult.Err -> state.problem = JsonResult.Err(result.message)
            }
        }
    }

    // A file picked for a new set fills a form instead of the rules in force: it is kept, and applied, by «Сохранить»,
    // like any set made by hand. A refusal is said on «Простой», where the file was picked.
    val setImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val result = readRoutingFile(ctx, uri)) {
                is org.maeneko.senawg.ui.FileResult.Ok -> {
                    state.fileProblem = null
                    state.form = importedSetForm(result.routing, importedSetName(result.name))
                }
                is org.maeneko.senawg.ui.FileResult.Err -> state.fileProblem = result.message
            }
        }
    }

    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val result = readRoutingFile(ctx, uri)) {
                // «Файл» only fills the editor: the rules go in force after «Применить», by the person's own hand.
                is org.maeneko.senawg.ui.FileResult.Ok ->
                    state.ifJsonClean { state.loadDraft(routingJsonText(result.routing)) }
                is org.maeneko.senawg.ui.FileResult.Err -> state.problem = JsonResult.Err(result.message)
            }
        }
    }

    fun openPicker(query: () -> Unit) = try {
        query()
    } catch (_: Exception) {
        state.problem = JsonResult.Err("На телефоне нет приложения для выбора файлов")
    }

    Dialog(
        onDismissRequest = { back() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().imePadding()) {
                    // [ ‹ 48 ] Конфигурация [ 48 ]
                    Row56 {
                        SenIconButton(SenIcon.Back, "Назад", { back() })
                        Text(
                            "Конфигурация", style = MaterialTheme.typography.titleLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 4.dp).weight(1f),
                        )
                        if (state.tab == ConfigTab.Advanced) {
                            AnimatedVisibility(state.jsonDirty, enter = fadeIn(SenMotion.fastEffects()), exit = fadeOut(SenMotion.fastEffects())) {
                                DirtyPill(Modifier.padding(end = 4.dp))
                            }
                            SenIconButton(SenIcon.Copy, "Скопировать правила", {
                                copyToClipboard(ctx, "Правила маршрутизации", state.jsonField.text)
                                state.note = "Правила скопированы"
                            })
                        } else {
                            // The slot stays so the title does not jump when the tabs change.
                            Spacer(Modifier.size(48.dp))
                        }
                    }
                    Segmented(
                        listOf("Простой", "Продвинутый"), state.tab.ordinal,
                        onSelect = { index -> state.tab = if (index == 0) ConfigTab.Simple else ConfigTab.Advanced },
                        modifier = Modifier.padding(start = screenMargin(), end = screenMargin(), top = 4.dp, bottom = 8.dp),
                    )
                    if (locked) Notice(
                        "Чтобы изменить маршрутизацию, отключите VPN",
                        modifier = Modifier.padding(start = screenMargin(), end = screenMargin(), bottom = 8.dp),
                    )
                    // The rules of settings.json this build could not read stay in the file: say it on both tabs, since
                    // «Простой» shows them as an empty list that looks like no rules at all.
                    rulesUnreadNotice(rulesUnread)?.let { text ->
                        Notice(text, modifier = Modifier.padding(start = screenMargin(), end = screenMargin(), bottom = 8.dp))
                    }
                    AnimatedContent(
                        state.tab,
                        Modifier.weight(1f).fillMaxWidth(),
                        transitionSpec = {
                            fadeIn(SenMotion.fadeThroughIn()) togetherWith fadeOut(SenMotion.fadeThroughOut()) using
                                SizeTransform(clip = false) { _, _ -> SenMotion.fadeThroughIn() }
                        },
                        label = "config-tab",
                    ) { tab ->
                        when (tab) {
                            ConfigTab.Simple -> SimpleTab(
                                routing = settings.routing,
                                profiles = profiles,
                                active = active,
                                locked = locked,
                                note = state.note,
                                problem = state.fileProblem,
                                onNewSet = {
                                    if (!locked) state.ifJsonClean {
                                        state.fileProblem = null
                                        state.newSetQuestion = true
                                    }
                                },
                                onApply = { profile ->
                                    state.ifJsonClean {
                                        onApplyProfile(profile)
                                        state.note = "Набор «${profile.name}» применён"
                                    }
                                },
                                onApplyDefault = {
                                    state.ifJsonClean {
                                        onApplyDefault()
                                        state.note = "Активны правила по умолчанию"
                                    }
                                },
                                onEdit = { profile ->
                                    state.ifJsonClean {
                                        // The saved rules of the set, not the ones in force: a set is its own snapshot.
                                        state.form = editSetForm(profile.name, profile.routing)
                                    }
                                },
                                onDelete = { profile -> state.deleteQuestion = profile.name },
                            )
                            ConfigTab.Advanced -> {
                                val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                                AdvancedTab(
                                    state = state,
                                    settings = settings,
                                    locked = locked,
                                    imeVisible = imeVisible,
                                    focus = jsonFocus,
                                    onApply = {
                                        when (val result = parseRoutingJson(state.jsonField.text)) {
                                            is JsonResult.Ok -> {
                                                onApplyRouting(result.routing)
                                                state.applied(result.routing)
                                            }
                                            is JsonResult.Err -> {
                                                state.refused(result)
                                                jsonFocus.requestFocus()
                                            }
                                        }
                                    },
                                    onRollback = {
                                        state.jsonText = state.jsonBase
                                        state.jsonField = androidx.compose.ui.text.input.TextFieldValue(state.jsonBase)
                                        state.problem = null
                                    },
                                    onExport = { openPicker { export.launch(exportName()) } },
                                    onImport = { openPicker { importer.launch(ROUTING_FILE_MIMES) } },
                                    onFile = { openPicker { file.launch(ROUTING_FILE_MIMES) } },
                                )
                            }
                        }
                    }
                }

                // The form is a route of its own, over this one: it slides up, the config waits under it.
                var lastForm by remember { mutableStateOf<SetFormState?>(null) }
                state.form?.let { lastForm = it }
                AnimatedVisibility(
                    state.form != null,
                    enter = slideInVertically(tween(SenMotion.Medium2, easing = SenMotion.EmphasizedDecelerate)) { it / 8 } +
                        fadeIn(tween(SenMotion.Medium2, easing = SenMotion.EmphasizedDecelerate)),
                    exit = slideOutVertically(tween(SenMotion.Short2, easing = SenMotion.EmphasizedAccelerate)) { it / 8 } +
                        fadeOut(tween(SenMotion.Short2, easing = SenMotion.EmphasizedAccelerate)),
                ) {
                    lastForm?.let { form ->
                        SetEditorScreen(
                            form = form,
                            existingNames = profiles.map { it.name },
                            locked = locked,
                            onClose = { closeForm() },
                            onSave = {
                                when (val result = onSaveForm(form)) {
                                    is ProfileResult.Ok -> {
                                        state.form = null
                                        state.note = "Набор «${form.name.trim()}» сохранён"
                                    }
                                    is ProfileResult.Err -> form.error = result.message
                                }
                            },
                        )
                    }
                }
            }
        }

        // The questions stand over the route, one at a time.
        state.deleteQuestion?.let { name ->
            val isActive = active != null && active.equals(name, true)
            var error by remember(name) { mutableStateOf<String?>(null) }
            SenDialog(
                title = "Удалить набор?",
                onClose = { state.deleteQuestion = null },
                actions = {
                    SenButton("Отмена", { state.deleteQuestion = null }, variant = BtnVariant.Tonal)
                    SenButton("Удалить", {
                        when (val result = onDeleteProfile(name)) {
                            is ProfileResult.Ok -> {
                                state.deleteQuestion = null
                                state.note = "Набор «$name» удалён"
                            }
                            is ProfileResult.Err -> error = result.message
                        }
                    }, variant = BtnVariant.Danger, icon = SenIcon.Trash)
                },
            ) {
                Text(
                    "Набор «$name» удалится. Правила, которые действуют сейчас, останутся как есть.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (isActive) Text("Набор больше не будет активным.", style = MaterialTheme.typography.bodyMedium)
                error?.let { ErrorText(it) }
            }
        }

        state.discardQuestion?.let { action ->
            SenDialog(
                title = "Отбросить изменения?",
                onClose = { state.discardQuestion = null },
                actions = {
                    SenButton("Отмена", { state.discardQuestion = null }, variant = BtnVariant.Tonal)
                    SenButton("Продолжить", {
                        state.discardQuestion = null
                        action()
                    })
                },
            ) {
                Text(state.discardMessage, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    // «Создать» or «Импортировать»: the two ways a set begins, over the list the button stands on. It is a window of its
    // own beside the route's, not inside it: a sheet nested in this dialog lays its content out where the route's own
    // insets put it and takes taps in the wrong place. It closes by itself when the VPN comes up — the rules are frozen,
    // so there is nothing to begin.
    if (state.newSetQuestion) {
        LaunchedEffect(locked) { if (locked) state.newSetQuestion = false }
        NewSetSheet(
            onCreate = {
                state.newSetQuestion = false
                state.fileProblem = null
                state.ifJsonClean { state.form = newSetForm(settings.routing) }
            },
            onImport = {
                state.newSetQuestion = false
                state.fileProblem = null
                openPicker { setImporter.launch(ROUTING_FILE_MIMES) }
            },
            onDismiss = { state.newSetQuestion = false },
        )
    }
}

/** A 56 dp line under the status bar, for the route's own title. */
@Composable
private fun Row56(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The sets: their list, the hint under it, and the pinned button that makes another. */
@Composable
private fun SimpleTab(
    routing: RoutingSettings,
    profiles: List<RoutingProfile>,
    active: String?,
    locked: Boolean,
    note: String?,
    problem: String?,
    onNewSet: () -> Unit,
    onApply: (RoutingProfile) -> Unit,
    onApplyDefault: () -> Unit,
    onEdit: (RoutingProfile) -> Unit,
    onDelete: (RoutingProfile) -> Unit,
) {
    val scroll = rememberScrollState()
    val scrolled = scroll.value > 0
    Column(Modifier.fillMaxSize()) {
        Text(
            if (profiles.size > 12) "Наборы · ${profiles.size}" else "Наборы",
            Modifier.padding(start = screenMargin(), end = screenMargin(), top = 8.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(start = screenMargin(), end = screenMargin(), bottom = 84.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            SetsGroupHead()
            // One card cut into rows, as a key's servers are: «По умолчанию» is always the first row — the rules in
            // force themselves, with no name to change and nothing to delete. 2dp of the page shows between the rows.
            val rows = routingRows(routing, active, profiles)
            Column(verticalArrangement = Arrangement.spacedBy(SenDimens.seam)) {
                rows.forEachIndexed { index, row ->
                    val profile = row.profile
                    SetRow(
                        name = row.name,
                        subtitle = row.subtitle,
                        active = row.active,
                        enabled = !locked,
                        onApply = { if (profile == null) onApplyDefault() else onApply(profile) },
                        onEdit = profile?.let { set -> { onEdit(set) } },
                        onDelete = profile?.let { set -> { onDelete(set) } },
                        icon = if (profile == null) SenIcon.Shield else SenIcon.Sliders,
                        applyLabel = if (profile == null) "Применить правила по умолчанию" else "Применить набор «${row.name}»",
                        shape = setSegmentShape(index, rows.size),
                    )
                }
            }
            if (profiles.isEmpty()) SetsEmpty()
            Text(
                "«По умолчанию» — правила без набора. Нажмите на набор, чтобы применить его.",
                Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp)),
                color = MaterialTheme.sen.onSurfaceMuted,
            )
            NoteLine(note)
        }
        // Pinned: making a set is the tab's main action, and a list of twelve must not push it out of reach.
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                HorizontalDivider(thickness = 1.dp, color = if (scrolled) MaterialTheme.sen.outlineVariant else Color.Transparent)
                // A file the picker handed back and the rules refused: said here, under the list, where the pick was
                // made — «Продвинутый» has its own card, and a refusal must not wait on a visit to another tab.
                problem?.let {
                    Notice(
                        it, error = true,
                        Modifier.padding(start = screenMargin(), end = screenMargin(), top = 8.dp),
                    )
                }
                Box(Modifier.padding(start = screenMargin(), end = screenMargin(), top = 8.dp)) {
                    SenButton(
                        "Создать набор", onNewSet, Modifier.heightIn(min = 48.dp),
                        icon = SenIcon.Plus, enabled = !locked, block = true,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/**
 * «Новый набор»: the two ways a set begins — from the rules in force, or from a file — as a short bottom sheet, the way
 * the servers are picked. The list of sets stays behind the scrim, so the choice reads as a step of it, not a new route.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewSetSheet(
    onCreate: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        scrimColor = MaterialTheme.sen.scrim,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text("Новый набор", Modifier.padding(start = 24.dp, end = 24.dp), style = MaterialTheme.typography.titleLarge)
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(SenDimens.seam),
            ) {
                NewSetChoice(
                    index = 0, count = 2, icon = SenIcon.Plus,
                    title = "Создать", subtitle = "С нуля, из текущих правил",
                    onClick = onCreate,
                )
                NewSetChoice(
                    index = 1, count = 2, icon = SenIcon.Import,
                    title = "Импортировать", subtitle = "Из файла .json",
                    onClick = onImport,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** One way into a new set: the rounded mark, the name and its line, in the same dress as a row of «Наборы». */
@Composable
private fun NewSetChoice(
    index: Int,
    count: Int,
    icon: SenIcon,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = setSegmentShape(index, count),
        color = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(scheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                SenIconImage(icon, size = 22.dp, tint = MaterialTheme.sen.onSurfaceMuted)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.sen.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            SenIconImage(SenIcon.Forward, size = 18.dp, tint = MaterialTheme.sen.onSurfaceMuted)
        }
    }
}

/** The routing as JSON with its five actions; the hint and the bar step aside while the keyboard is up. */
@Composable
private fun AdvancedTab(
    state: RoutingConfigState,
    settings: UiSettings,
    locked: Boolean,
    imeVisible: Boolean,
    focus: androidx.compose.ui.focus.FocusRequester,
    onApply: () -> Unit,
    onRollback: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onFile: () -> Unit,
) {
    // Entering the tab reads the saved routing, unless a changed draft is waiting here already.
    LaunchedEffect(Unit) { state.enterAdvanced(settings.routing) }
    Column(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            !imeVisible,
            enter = fadeIn(SenMotion.fastEffects()),
            exit = fadeOut(SenMotion.fastEffects()),
        ) {
            Text(
                "Правила так, как они сохраняются. Правки вступают в силу после «Применить».",
                Modifier.padding(start = screenMargin(), end = screenMargin(), top = 2.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted, maxLines = 2,
            )
        }
        JsonEditor(
            state.jsonField,
            { state.typed(it) },
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = screenMargin()),
            enabled = !locked,
            focusRequester = focus,
        )
        ProblemCard(state.problem, Modifier.padding(start = screenMargin(), end = screenMargin(), top = 8.dp))
        NoteLine(state.note)
        AnimatedVisibility(
            !imeVisible,
            enter = fadeIn(SenMotion.fastEffects()),
            exit = fadeOut(SenMotion.fastEffects()),
        ) {
            ActionTileBar(
                // The five labels sit on the very bottom edge: without the inset the gesture pill covers «Экспорт».
                modifier = Modifier.navigationBarsPadding(),
                canApply = state.jsonDirty && !locked && !state.busy,
                canRollback = state.jsonDirty && !locked && !state.busy,
                canExport = !state.busy,
                canImport = !locked && !state.busy,
                canFile = !state.busy,
                onApply = onApply,
                onRollback = onRollback,
                onExport = onExport,
                onImport = onImport,
                onFile = onFile,
            )
        }
    }
}
