package org.maeneko.senawg.ui.components

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maeneko.senawg.core.routing.ANDROID_CAPABILITIES
import org.maeneko.senawg.core.routing.AdvancedRule
import org.maeneko.senawg.core.routing.Final
import org.maeneko.senawg.core.routing.LineIssue
import org.maeneko.senawg.core.routing.MAX_ADVANCED_RULES
import org.maeneko.senawg.core.routing.MAX_ROUTING_NAME
import org.maeneko.senawg.core.routing.MAX_ROUTING_TEXT
import org.maeneko.senawg.core.routing.RouteAction
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.asAdvanced
import org.maeneko.senawg.core.routing.asLists
import org.maeneko.senawg.core.routing.inertRouting
import org.maeneko.senawg.core.routing.parseRouting
import org.maeneko.senawg.core.routing.parseRoutingText
import org.maeneko.senawg.core.routing.planRouting
import org.maeneko.senawg.core.routing.resolveRouting
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

private const val SLIDE_OUT_MS = SenMotion.Short2
private const val SLIDE_IN_MS = SenMotion.Medium1

/** Applications of a list shown before «Показать все». */
private const val APPS_SHOWN = 5

private val ACTION_LABELS = listOf("Через VPN", "Напрямую", "Блокировать")
private val ACTIONS = listOf(RouteAction.PROXY, RouteAction.DIRECT, RouteAction.BLOCK)

/**
 * The split-tunnelling editor. First two tabs, «Через VPN» and «В обход VPN», each its own list of sites and applications, both in
 * force at once, and «Всё остальное» for the rest; «Продвинутые» at the bottom opens rules in order, put in force by their switch.
 * What is not in force is shown dimmed and not changed, and switching keeps both. Everything typed is saved as it is typed; a line
 * that does not parse is explained under its field and skipped. [locked]: shown, not changed (the VPN is on). [advancedOpen]: the
 * sheet keeps it, for its title's way back.
 */
@Composable
fun RoutingEditor(
    value: RoutingSettings,
    onChange: ((RoutingSettings) -> RoutingSettings) -> Unit,
    strictPrivateDns: Boolean,
    locked: Boolean,
    advancedOpen: Boolean,
    onAdvancedOpen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val rulesOn = value.mode == RoutingMode.RULES
    val plan = remember(value) { planRouting(value, ctx.packageName) }
    val inert = remember(value) { inertRouting(resolveRouting(value, ANDROID_CAPABILITIES)) }
    // The applications already chosen, and what to do with the new choice.
    var picking by remember { mutableStateOf<Pair<List<String>, (List<String>) -> Unit>?>(null) }
    var help by remember { mutableStateOf(false) }

    // Forward to «Продвинутые» the page comes in from the right, back to the lists from the left; the sheet's height follows.
    AnimatedContent(
        advancedOpen, modifier,
        transitionSpec = {
            val dir = if (targetState) 1 else -1
            (slideInHorizontally(tween(SLIDE_IN_MS, SLIDE_OUT_MS, SenMotion.EmphasizedDecelerate)) { dir * it / 5 } + fadeIn(tween(SLIDE_IN_MS, SLIDE_OUT_MS, SenMotion.EmphasizedDecelerate))) togetherWith
                (slideOutHorizontally(tween(SLIDE_OUT_MS, easing = SenMotion.EmphasizedAccelerate)) { -dir * it / 5 } + fadeOut(tween(SLIDE_OUT_MS, easing = SenMotion.EmphasizedAccelerate))) using
                SizeTransform(clip = false) { _, _ -> tween(SLIDE_IN_MS + SLIDE_OUT_MS, easing = SenMotion.EmphasizedDecelerate) }
        },
        label = "routing",
    ) { open ->
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!open) {
            if (rulesOn) Hint("Сейчас действуют продвинутые правила, эти списки не применяются. Выключить их — в «Продвинутых».", warn = true)
            Column(Modifier.alpha(if (rulesOn) 0.38f else 1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ListTabs(value, onChange, locked || rulesOn) { chosen, done -> picking = chosen to done }
            }
        } else {
            // With the lists in force, the rules they would start from.
            val advanced = remember(value) { asAdvanced(value) }
            val errors = remember(advanced) { parseRouting(advanced).ruleErrors }
            SwitchRow(
                rulesOn, "Использовать продвинутые правила",
                { on -> onChange { if (on) asAdvanced(it) else asLists(it) } },
                hint = if (rulesOn) null else "Сейчас действуют списки «Через VPN» и «В обход VPN»", enabled = !locked,
            )
            // Off: the rules are only shown, dimmed, until the switch puts them in force.
            Column(Modifier.alpha(if (rulesOn) 1f else 0.38f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Rules(advanced, errors, onChange, locked || !rulesOn) { chosen, done -> picking = chosen to done }
            }
        }

        RoutingHints(strictPrivateDns, inert != null, plan.warnings)
        if (open) SenButton("Как писать правила", { help = true }, variant = BtnVariant.Text, icon = SenIcon.Info)
        // At the very bottom, across the sheet: the way to the rules and back.
        SenButton(
            if (open) "Назад" else "Продвинутые", { onAdvancedOpen(!open) }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
            variant = BtnVariant.Tonal, icon = if (open) SenIcon.Back else null, trailingIcon = if (open) null else SenIcon.Forward,
        )
    }
    }

    picking?.let { (chosen, done) -> AppPickerDialog(chosen, onDone = { apps -> done(apps); picking = null }, onClose = { picking = null }) }
    if (help) RoutingHelp { help = false }
}

/**
 * The two lists, a tab each, and «Всё остальное». These are the «Списки» the desktop has (proxy and direct), so it reads them as they
 * are; the first change turns «Простой» into them. A block list, which only «Продвинутые» start, is shown under them while it has lines.
 */
@Composable
private fun ListTabs(value: RoutingSettings, onChange: ((RoutingSettings) -> RoutingSettings) -> Unit, locked: Boolean, pickApps: (List<String>, (List<String>) -> Unit) -> Unit) {
    val shown = remember(value) { asLists(value) }
    var tab by rememberSaveable { mutableStateOf(0) }
    val action = if (tab == 0) RouteAction.PROXY else RouteAction.DIRECT
    fun edit(change: (RoutingSettings) -> RoutingSettings) = onChange { change(asLists(it)) }
    fun setList(change: (String) -> String) = edit { if (action == RouteAction.PROXY) it.copy(proxy = change(it.proxy)) else it.copy(direct = change(it.direct)) }

    // The tabs only show a list: they work while the rest is locked.
    Segmented(listOf("Через VPN", "В обход VPN"), tab, onSelect = { tab = it })
    val (sites, apps) = remember(shown, action) { splitApps(shown.list(action)) }
    // key: each tab its own field, so what is typed in one never shows up in the other.
    key(action) {
        TextArea(
            label = "Сайты, по одному в строке",
            // Errors of the sites alone, so their line numbers are the field's.
            value = sites, errors = remember(sites) { parseRoutingText(sites, action).errors }, locked = locked,
            placeholder = "example.com\nvideo.example.org",
            onValue = { t -> setList { joinApps(t, splitApps(it).second) } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // The way to add on top, by the title, so a long list never pushes it out of reach.
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Приложения", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.weight(1f))
            if (!locked) SenButton(
                "Добавить приложение",
                { pickApps(apps) { chosen -> setList { list -> joinApps(splitApps(list).first, chosen) } } },
                variant = BtnVariant.Text, icon = SenIcon.Plus,
            )
        }
        // A few at first, the rest on demand: each tab its own.
        var all by rememberSaveable(action) { mutableStateOf(false) }
        (if (all) apps else apps.take(APPS_SHOWN)).forEach { pkg -> AppRow(pkg, { setList { list -> splitApps(list).let { (t, a) -> joinApps(t, a - pkg) } } }, locked) }
        if (apps.size > APPS_SHOWN) SenButton(
            if (all) "Свернуть" else "Показать все (${apps.size})", { all = !all },
            variant = BtnVariant.Text, trailingIcon = if (all) SenIcon.Up else SenIcon.Down,
        )
    }
    if (shown.block.isNotBlank()) TextArea(
        label = "Блокировать", value = shown.block, errors = remember(shown.block) { parseRoutingText(shown.block, RouteAction.BLOCK).errors }, locked = locked,
        placeholder = "", onValue = { t -> edit { it.copy(block = t) } },
    )
    Column {
        Text("Всё остальное", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 12.dp))
        Choice(shown.`final` == Final.PROXY, "Через VPN", { edit { it.copy(`final` = Final.PROXY) } }, enabled = !locked)
        Choice(shown.`final` == Final.DIRECT, "Напрямую", { edit { it.copy(`final` = Final.DIRECT) } }, enabled = !locked)
    }
}

/** A chosen application: its name and package (or that it is not installed), and a way to take it off. */
@Composable
private fun AppRow(pkg: String, onRemove: () -> Unit, locked: Boolean) {
    val pm = LocalContext.current.packageManager
    val label = remember(pkg) { runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label ?: pkg, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (label != null) Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, fontFamily = Mono, maxLines = 1)
            else Text("не установлено", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        if (!locked) SenIconButton(SenIcon.Trash, "Убрать", onRemove, danger = true)
    }
}

private val PROCESS_LINE = Regex("^\\s*processName:\\s*(\\S+)\\s*$", RegexOption.IGNORE_CASE)

/** A list's lines split into what the field shows (sites, notes) and the applications (`processName:`), which are listed apart. */
internal fun splitApps(text: String): Pair<String, List<String>> {
    val lines = text.split('\n')
    val apps = lines.mapNotNull { PROCESS_LINE.matchEntire(it)?.groupValues?.get(1) }.distinct()
    return lines.filter { PROCESS_LINE.matchEntire(it) == null }.joinToString("\n") to apps
}

/**
 * Back into one list: the sites exactly as typed, the applications after them. Not trimmed: a line just begun («a.com\n») comes back
 * from [splitApps] as it is, so the field keeps it.
 */
internal fun joinApps(sites: String, apps: List<String>): String =
    (listOf(sites).filter { it.isNotEmpty() } + apps.map { "processName:$it" }).joinToString("\n")

/** A rule's lines with exactly these applications: the lines of the others dropped, the new ones added at the end, the rest where they were. */
internal fun withApps(text: String, apps: List<String>): String {
    fun app(line: String) = PROCESS_LINE.matchEntire(line)?.groupValues?.get(1)
    val lines = text.split('\n').filter { line -> app(line)?.let { it in apps } ?: true }
    val have = lines.mapNotNull(::app).toSet()
    return (listOf(lines.joinToString("\n").trimEnd('\n', ' ')).filter { it.isNotEmpty() } + apps.filter { it !in have }.map { "processName:$it" }).joinToString("\n")
}

@Composable
private fun Rules(
    value: RoutingSettings,
    errors: List<List<LineIssue>>,
    onChange: ((RoutingSettings) -> RoutingSettings) -> Unit,
    locked: Boolean,
    pickApps: (List<String>, (List<String>) -> Unit) -> Unit,
) {
    Column {
        Text("Всё остальное", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 12.dp))
        Choice(value.`final` == Final.PROXY, "Через VPN", { onChange { it.copy(`final` = Final.PROXY) } }, enabled = !locked)
        Choice(value.`final` == Final.DIRECT, "Напрямую", { onChange { it.copy(`final` = Final.DIRECT) } }, enabled = !locked)
    }
    SenTextField(
        value.name, { t -> onChange { it.copy(name = t.take(MAX_ROUTING_NAME)) } },
        Modifier.fillMaxWidth(), label = "Название набора", readOnly = locked,
    )
    Text("Правила проверяются сверху вниз: первое подходящее решает.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 4.dp))
    fun edit(i: Int, change: (AdvancedRule) -> AdvancedRule) = onChange { s -> s.copy(rules = s.rules.mapIndexed { j, r -> if (j == i) change(r) else r }) }
    value.rules.forEachIndexed { i, rule ->
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SenTextField(rule.name, { t -> edit(i) { it.copy(name = t.take(MAX_ROUTING_NAME)) } }, Modifier.weight(1f), placeholder = "Название правила", readOnly = locked)
                    if (!locked) {
                        SenIconButton(SenIcon.Up, "Выше", { onChange { s -> s.copy(rules = s.rules.swap(i, i - 1)) } }, enabled = i > 0)
                        SenIconButton(SenIcon.Down, "Ниже", { onChange { s -> s.copy(rules = s.rules.swap(i, i + 1)) } }, enabled = i < value.rules.lastIndex)
                        SenIconButton(SenIcon.Trash, "Удалить правило", { onChange { s -> s.copy(rules = s.rules.filterIndexed { j, _ -> j != i }) } }, danger = true)
                    }
                }
                SwitchRow(rule.enabled, "Правило включено", { v -> edit(i) { it.copy(enabled = v) } }, enabled = !locked)
                Segmented(ACTION_LABELS, ACTIONS.indexOf(rule.action), onSelect = { k -> edit(i) { it.copy(action = ACTIONS[k]) } }, enabled = !locked)
                TextArea(
                    label = null, value = rule.lines, errors = errors.getOrNull(i).orEmpty(), locked = locked,
                    placeholder = "suffix:example.com\nip:203.0.113.0/24\nprocessName:org.telegram.messenger",
                    onValue = { t -> edit(i) { it.copy(lines = t) } },
                    onApp = { pickApps(splitApps(rule.lines).second) { chosen -> edit(i) { r -> r.copy(lines = withApps(r.lines, chosen)) } } },
                )
            }
        }
    }
    if (!locked) SenButton(
        "Добавить правило",
        { onChange { s -> s.copy(rules = s.rules + AdvancedRule("Правило ${s.rules.size + 1}", RouteAction.PROXY, "")) } },
        variant = BtnVariant.Tonal, icon = SenIcon.Plus, enabled = value.rules.size < MAX_ADVANCED_RULES,
    )
}

private fun <T> List<T>.swap(a: Int, b: Int): List<T> {
    if (a !in indices || b !in indices) return this
    return toMutableList().also { val x = it[a]; it[a] = it[b]; it[b] = x }
}

/** A list of lines: typed text is kept locally so the cursor never jumps, and saved on every change. */
@Composable
private fun TextArea(label: String?, value: String, errors: List<LineIssue>, locked: Boolean, placeholder: String, onValue: (String) -> Unit, onApp: (() -> Unit)? = null) {
    var text by remember { mutableStateOf(value) }
    LaunchedEffect(value) { if (value != text) text = value } // changed from elsewhere: an app was added
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SenTextField(
            text, { t -> val cut = t.take(MAX_ROUTING_TEXT); text = cut; onValue(cut) }, Modifier.fillMaxWidth(),
            label = label, placeholder = placeholder, mono = true, multiline = true, error = errors.isNotEmpty(), readOnly = locked,
        )
        errors.take(5).forEach {
            Text("строка ${it.line}: ${it.message}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (errors.size > 5) Text("и ещё ${errors.size - 5}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
        if (onApp != null && !locked) SenButton("Добавить приложение", onApp, variant = BtnVariant.Text, icon = SenIcon.Plus)
    }
}

@Composable
private fun Hint(text: String, warn: Boolean = false) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 4.dp))
}

private data class InstalledApp(val label: String, val pkg: String)

/**
 * The launchable applications, searchable, with a box each: several can be chosen at once. Those [chosen] already come ticked, and
 * «Готово» gives the choice back (an application no longer installed stays in it).
 */
@Composable
private fun AppPickerDialog(chosen: List<String>, onDone: (List<String>) -> Unit, onClose: () -> Unit) {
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

/** Under both editors: what may keep the rules from working. */
@Composable
private fun RoutingHints(strictPrivateDns: Boolean, inert: Boolean, warnings: List<String>) {
    if (strictPrivateDns) Hint("Частный DNS телефона включён с именем сервера: система спрашивает адреса сайтов в обход нашего DNS, и правила по сайтам могут не сработать. Выберите «Автоматически» в настройках «Частный DNS».", warn = true)
    if (inert) Hint("Правила ничего не меняют: все они ведут туда же, куда «Всё остальное».", warn = true)
    warnings.forEach { Hint(it, warn = true) }
}

@Composable
private fun RoutingHelp(onClose: () -> Unit) {
    SenDialog(title = "Как писать правила", onClose = onClose, actions = { SenButton("Понятно", onClose) }) {
        val body = MaterialTheme.typography.bodySmall
        Text("Одно правило в строке. Строки с # — заметки. Первое подходящее правило решает; адреса, которых нет в правилах, идут туда, куда указано в «Всё остальное».", style = body)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "example.com" to "сайт и все его поддомены",
                "domain:example.com" to "только этот адрес",
                "suffix:example.com" to "сайт и все его поддомены",
                "keyword:ads" to "в имени есть слово",
                "regex:^ads\\d+\\." to "регулярное выражение",
                "ip:203.0.113.0/24" to "адрес или сеть",
                "processName:org.telegram.messenger" to "приложение (имя пакета)",
            ).forEach { (code, what) ->
                Column {
                    Text(code, style = MaterialTheme.typography.labelMedium, fontFamily = Mono)
                    Text(what, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
                }
            }
        }
        Text("Приложения решает сама система: «Через VPN» при «Всё остальное: Напрямую» пускает в туннель только выбранные приложения, и правила по сайтам рядом с ними не действуют. «Блокировать» для приложений, processPath и наборы geoip/geosite на Android не поддерживаются.", style = body)
    }
}
