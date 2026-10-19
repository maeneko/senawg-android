package org.maeneko.senawg.ui.components

import android.content.Intent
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import org.maeneko.senawg.core.routing.MAX_SIMPLE_APPS
import org.maeneko.senawg.core.routing.RouteAction
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.SimpleKind
import org.maeneko.senawg.core.routing.inertRouting
import org.maeneko.senawg.core.routing.listsFromSimple
import org.maeneko.senawg.core.routing.parseRouting
import org.maeneko.senawg.core.routing.planRouting
import org.maeneko.senawg.core.routing.resolveRouting
import org.maeneko.senawg.core.routing.rulesFromLists
import org.maeneko.senawg.ui.theme.sen

private val ACTION_LABELS = listOf("Через VPN", "Напрямую", "Блокировать")
private val ACTIONS = listOf(RouteAction.PROXY, RouteAction.DIRECT, RouteAction.BLOCK)

/**
 * The split-tunnelling editor, the desktop's: «Простой» (sites only) and «Продвинутый» (three lists, or rules in the user's own
 * order). Everything typed is saved as it is typed; a line that does not parse is explained under its field and skipped.
 */
@Composable
fun RoutingEditor(value: RoutingSettings, onChange: ((RoutingSettings) -> RoutingSettings) -> Unit, strictPrivateDns: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val parsed = remember(value) { parseRouting(value) }
    val plan = remember(value) { planRouting(value, ctx.packageName) }
    val inert = remember(value) { inertRouting(resolveRouting(value, ANDROID_CAPABILITIES)) }
    var picking by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var help by remember { mutableStateOf(false) }

    Column(modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Segmented(listOf("Простой", "Продвинутый"), if (value.mode == RoutingMode.SIMPLE) 0 else 1, onSelect = { i ->
            if (i == 0) onChange { it.copy(mode = RoutingMode.SIMPLE) }
            else onChange { s -> if (s.mode != RoutingMode.SIMPLE) s else (listsFromSimple(s) ?: s).copy(mode = RoutingMode.LISTS) }
        })
        if (value.mode != RoutingMode.SIMPLE) {
            Segmented(listOf("Списки", "По порядку"), if (value.mode == RoutingMode.LISTS) 0 else 1, onSelect = { i ->
                if (i == 0) onChange { it.copy(mode = RoutingMode.LISTS) }
                else onChange { s -> s.copy(mode = RoutingMode.RULES, rules = s.rules.ifEmpty { rulesFromLists(s) }) }
            })
        }

        when (value.mode) {
            RoutingMode.SIMPLE -> Simple(value, parsed.siteErrors, onChange) { add -> picking = add }
            RoutingMode.LISTS -> Lists(value, parsed.errors, onChange) { add -> picking = add }
            RoutingMode.RULES -> Rules(value, parsed.ruleErrors, onChange) { add -> picking = add }
        }

        if (strictPrivateDns) Hint("Частный DNS телефона включён с именем сервера: система спрашивает адреса сайтов в обход нашего DNS, и правила по сайтам могут не сработать. Выберите «Автоматически» в настройках «Частный DNS».", warn = true)
        if (inert != null) Hint("Правила ничего не меняют: все они ведут туда же, куда «Всё остальное».", warn = true)
        plan.warnings.forEach { Hint(it, warn = true) }
        Hint("Браузер с собственным защищённым DNS (DoH) тоже обходит правила по сайтам: отключите «Безопасный DNS» в его настройках.")
        SenButton("Как писать правила", { help = true }, variant = BtnVariant.Text, icon = SenIcon.Info)
    }

    picking?.let { add -> AppPickerDialog(onPick = { pkg -> add(pkg); picking = null }, onClose = { picking = null }) }
    if (help) RoutingHelp { help = false }
}

@Composable
private fun Simple(value: RoutingSettings, errors: List<LineIssue>, onChange: ((RoutingSettings) -> RoutingSettings) -> Unit, pickApp: (((String) -> Unit)) -> Unit) {
    val kind = value.simple.kind
    Column {
        Choice(kind == SimpleKind.EXCEPT, "Все сайты через VPN, кроме этих", { onChange { it.copy(simple = it.simple.copy(kind = SimpleKind.EXCEPT)) } })
        Choice(kind == SimpleKind.ONLY, "Через VPN только эти сайты", { onChange { it.copy(simple = it.simple.copy(kind = SimpleKind.ONLY)) } })
        Choice(kind == SimpleKind.BLOCK, "Заблокировать эти сайты", { onChange { it.copy(simple = it.simple.copy(kind = SimpleKind.BLOCK)) } })
    }
    TextArea(
        label = "Сайты, по одному в строке", value = value.simple.sites, errors = errors,
        placeholder = "example.com\nvideo.example.org", onValue = { t -> onChange { it.copy(simple = it.simple.copy(sites = t)) } },
    )
    if (kind != SimpleKind.BLOCK) {
        val pm = LocalContext.current.packageManager
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (kind == SimpleKind.ONLY) "Приложения через VPN" else "Приложения мимо VPN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
            value.simple.apps.forEach { pkg ->
                val label = remember(pkg) { runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label ?: pkg, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        if (label != null) Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, fontFamily = Mono, maxLines = 1)
                        else Text("не установлено", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
                    }
                    SenIconButton(SenIcon.Trash, "Убрать", { onChange { s -> s.copy(simple = s.simple.copy(apps = s.simple.apps - pkg)) } }, danger = true)
                }
            }
            SenButton(
                "Добавить приложение",
                { pickApp { pkg -> onChange { s -> if (pkg in s.simple.apps || s.simple.apps.size >= MAX_SIMPLE_APPS) s else s.copy(simple = s.simple.copy(apps = s.simple.apps + pkg)) } } },
                variant = BtnVariant.Text, icon = SenIcon.Plus,
            )
        }
    }
}

@Composable
private fun Lists(
    value: RoutingSettings,
    errors: Map<RouteAction, List<LineIssue>>,
    onChange: ((RoutingSettings) -> RoutingSettings) -> Unit,
    pickApp: (((String) -> Unit)) -> Unit,
) {
    Column {
        Text("Всё остальное", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 12.dp))
        Choice(value.`final` == Final.PROXY, "Через VPN", { onChange { it.copy(`final` = Final.PROXY) } })
        Choice(value.`final` == Final.DIRECT, "Напрямую", { onChange { it.copy(`final` = Final.DIRECT) } })
    }
    ACTIONS.forEachIndexed { i, action ->
        TextArea(
            label = ACTION_LABELS[i], value = value.list(action), errors = errors[action].orEmpty(),
            placeholder = "suffix:example.com\nip:203.0.113.0/24\nprocessName:org.telegram.messenger",
            onValue = { t ->
                onChange {
                    when (action) {
                        RouteAction.PROXY -> it.copy(proxy = t)
                        RouteAction.DIRECT -> it.copy(direct = t)
                        RouteAction.BLOCK -> it.copy(block = t)
                    }
                }
            },
            onApp = { pickApp { pkg -> onChange { s -> s.withLine(action, "processName:$pkg") } } },
        )
    }
}

private fun RoutingSettings.withLine(action: RouteAction, line: String): RoutingSettings {
    fun add(text: String) = if (text.isBlank()) line else text.trimEnd('\n', ' ') + "\n" + line
    return when (action) {
        RouteAction.PROXY -> copy(proxy = add(proxy))
        RouteAction.DIRECT -> copy(direct = add(direct))
        RouteAction.BLOCK -> copy(block = add(block))
    }
}

@Composable
private fun Rules(
    value: RoutingSettings,
    errors: List<List<LineIssue>>,
    onChange: ((RoutingSettings) -> RoutingSettings) -> Unit,
    pickApp: (((String) -> Unit)) -> Unit,
) {
    Column {
        Text("Всё остальное", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 12.dp))
        Choice(value.`final` == Final.PROXY, "Через VPN", { onChange { it.copy(`final` = Final.PROXY) } })
        Choice(value.`final` == Final.DIRECT, "Напрямую", { onChange { it.copy(`final` = Final.DIRECT) } })
    }
    SenTextField(
        value.name, { t -> onChange { it.copy(name = t.take(MAX_ROUTING_NAME)) } },
        Modifier.fillMaxWidth(), label = "Название набора",
    )
    fun edit(i: Int, change: (AdvancedRule) -> AdvancedRule) = onChange { s -> s.copy(rules = s.rules.mapIndexed { j, r -> if (j == i) change(r) else r }) }
    value.rules.forEachIndexed { i, rule ->
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SenTextField(rule.name, { t -> edit(i) { it.copy(name = t.take(MAX_ROUTING_NAME)) } }, Modifier.weight(1f), placeholder = "Название правила")
                    SenIconButton(SenIcon.Up, "Выше", { onChange { s -> s.copy(rules = s.rules.swap(i, i - 1)) } }, enabled = i > 0)
                    SenIconButton(SenIcon.Down, "Ниже", { onChange { s -> s.copy(rules = s.rules.swap(i, i + 1)) } }, enabled = i < value.rules.lastIndex)
                    SenIconButton(SenIcon.Trash, "Удалить правило", { onChange { s -> s.copy(rules = s.rules.filterIndexed { j, _ -> j != i }) } }, danger = true)
                }
                SwitchRow(rule.enabled, "Правило включено", { v -> edit(i) { it.copy(enabled = v) } })
                Segmented(ACTION_LABELS, ACTIONS.indexOf(rule.action), onSelect = { k -> edit(i) { it.copy(action = ACTIONS[k]) } })
                TextArea(
                    label = null, value = rule.lines, errors = errors.getOrNull(i).orEmpty(),
                    placeholder = "suffix:example.com\nprocessName:org.telegram.messenger",
                    onValue = { t -> edit(i) { it.copy(lines = t) } },
                    onApp = { pickApp { pkg -> edit(i) { r -> r.copy(lines = if (r.lines.isBlank()) "processName:$pkg" else r.lines.trimEnd('\n', ' ') + "\nprocessName:$pkg") } } },
                )
            }
        }
    }
    SenButton(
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
private fun TextArea(label: String?, value: String, errors: List<LineIssue>, placeholder: String, onValue: (String) -> Unit, onApp: (() -> Unit)? = null) {
    var text by remember { mutableStateOf(value) }
    LaunchedEffect(value) { if (value != text) text = value } // changed from elsewhere: an app was added
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SenTextField(
            text, { t -> val cut = t.take(MAX_ROUTING_TEXT); text = cut; onValue(cut) }, Modifier.fillMaxWidth(),
            label = label, placeholder = placeholder, mono = true, multiline = true, error = errors.isNotEmpty(),
        )
        errors.take(5).forEach {
            Text("строка ${it.line}: ${it.message}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (errors.size > 5) Text("и ещё ${errors.size - 5}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
        if (onApp != null) SenButton("Добавить приложение", onApp, variant = BtnVariant.Text, icon = SenIcon.Plus)
    }
}

@Composable
private fun Hint(text: String, warn: Boolean = false) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 4.dp))
}

private data class InstalledApp(val label: String, val pkg: String)

/** The launchable applications, searchable; picking one adds a `processName:` line for it. */
@Composable
private fun AppPickerDialog(onPick: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var query by remember { mutableStateOf("") }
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
        title = "Приложение",
        onClose = onClose,
        actions = { SenButton("Отмена", onClose, variant = BtnVariant.Tonal) },
    ) {
        SenTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Поиск")
        when {
            shown == null -> Text("Загружаю список…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            shown.isEmpty() -> Text("Ничего не найдено", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            else -> LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
                items(shown, key = { it.pkg }) { app ->
                    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(app.pkg) }.padding(horizontal = 4.dp, vertical = 8.dp)) {
                        Text(app.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text(app.pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, fontFamily = Mono, maxLines = 1)
                    }
                }
            }
        }
    }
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
