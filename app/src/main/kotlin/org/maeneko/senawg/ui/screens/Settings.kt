package org.maeneko.senawg.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.core.format.formatBytes
import org.maeneko.senawg.core.log.LogEntry
import org.maeneko.senawg.core.settings.ByteUnits
import org.maeneko.senawg.core.settings.RECHECK_MAX
import org.maeneko.senawg.core.settings.RECHECK_MIN
import org.maeneko.senawg.core.settings.RECHECK_PRESETS
import org.maeneko.senawg.core.settings.ThemeMode
import org.maeneko.senawg.core.settings.TrafficView
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.isIpAddress
import org.maeneko.senawg.core.settings.validRecheck
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.CheckRow
import org.maeneko.senawg.ui.components.Choice
import org.maeneko.senawg.ui.components.Mono
import org.maeneko.senawg.ui.components.RoutingEditor
import org.maeneko.senawg.ui.components.Segmented
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenTextField
import org.maeneko.senawg.ui.components.SettingsGroup
import org.maeneko.senawg.ui.components.UpdateCard
import org.maeneko.senawg.ui.components.UpdateUi
import org.maeneko.senawg.ui.components.SwitchRow
import org.maeneko.senawg.ui.components.rememberPageScroll
import org.maeneko.senawg.ui.theme.sen

enum class SettingsTab(val label: String) { App("Приложение"), Interface("Интерфейс"), Network("Сеть"), Diagnostics("Диагностика") }

/** Sample session for the previews: 152.4 MB down, 23.1 MB up. */
private const val RX = 152_400_000L
private const val TX = 23_100_000L

private val RECHECK_LABELS = mapOf(30 to "Каждые 30 секунд", 60 to "Раз в минуту", 300 to "Раз в 5 минут", 0 to "Только при подключении")
private val RECHECK_ORDER = listOf(30, 60, 300, 0)

class AppFacts(
    val version: String,
    val engine: String,
    val notificationsGranted: Boolean,
    val canAskNotifications: Boolean,
    val dynamicColorAvailable: Boolean,
    /** The system does not hold the app back to save battery: the VPN and the keys' refresh run as they should. */
    val batteryUnrestricted: Boolean = true,
    /** Private DNS pinned to a host name: the system asks its own resolver, around ours. */
    val strictPrivateDns: Boolean = false,
    /** SenAWG is the system's always-on VPN; null when the system does not say. */
    val alwaysOn: Boolean? = null,
    /** …and the system blocks connections without it. */
    val lockdown: Boolean? = null,
)

@Composable
fun SettingsTabs(tab: SettingsTab, onTab: (SettingsTab) -> Unit, modifier: Modifier = Modifier) {
    Segmented(SettingsTab.entries.map { it.label }, tab.ordinal, onSelect = { onTab(SettingsTab.entries[it]) }, modifier = modifier, scrollable = true)
}

/** The open tab's panel; its tab bar is [SettingsTabs]. */
@Composable
fun SettingsScreen(
    tab: SettingsTab,
    settings: UiSettings,
    keyDns: List<String>,
    facts: AppFacts,
    logs: List<LogEntry>,
    onChange: ((UiSettings) -> UiSettings) -> Unit,
    onClearLogs: () -> Unit,
    onOpenVpnSettings: () -> Unit,
    onAskNotifications: () -> Unit,
    onAllowBackground: () -> Unit = {},
    onReport: (() -> Unit)? = null,
    update: UpdateUi? = null,
    modifier: Modifier = Modifier,
) {
    if (tab == SettingsTab.Diagnostics) {
        // The journal takes the whole height and scrolls on its own.
        LogsPanel(logs, onClearLogs, modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), onReport)
        return
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberPageScroll()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when (tab) {
            SettingsTab.Interface -> InterfaceTab(settings, facts, onChange)
            SettingsTab.Network -> NetworkTab(settings, keyDns, facts, onChange)
            SettingsTab.App -> AppTab(facts, settings.units, update, onOpenVpnSettings, onAskNotifications, onAllowBackground)
            SettingsTab.Diagnostics -> Unit
        }
    }
}

@Composable
private fun InterfaceTab(s: UiSettings, facts: AppFacts, onChange: ((UiSettings) -> UiSettings) -> Unit) {
    SettingsGroup("Тема") {
        Choice(s.theme == ThemeMode.SYSTEM, "Как в системе", { onChange { it.copy(theme = ThemeMode.SYSTEM) } }, "светлая или тёмная — по настройке телефона")
        Choice(s.theme == ThemeMode.LIGHT, "Светлая", { onChange { it.copy(theme = ThemeMode.LIGHT) } })
        Choice(s.theme == ThemeMode.DARK, "Тёмная", { onChange { it.copy(theme = ThemeMode.DARK) } })
        if (facts.dynamicColorAvailable) {
            SwitchRow(s.dynamicColor, "Цвета Material You", { v -> onChange { it.copy(dynamicColor = v) } }, "Взять цвета из обоев вместо фирменного оранжевого.")
        }
    }
    SettingsGroup("Расход интернета", "Под кнопкой подключения, считается с момента подключения.") {
        Choice(s.traffic == TrafficView.TOTAL, "Сколько потрачено всего", { onChange { it.copy(traffic = TrafficView.TOTAL) } }, "потрачено ${formatBytes(RX + TX, s.units)}", mono = true)
        Choice(s.traffic == TrafficView.SPLIT, "Отдельно скачано и отправлено", { onChange { it.copy(traffic = TrafficView.SPLIT) } }, "↓ ${formatBytes(RX, s.units)}   ↑ ${formatBytes(TX, s.units)}", mono = true)
        Choice(s.traffic == TrafficView.HIDDEN, "Не показывать", { onChange { it.copy(traffic = TrafficView.HIDDEN) } })
    }
    SettingsGroup("Единицы") {
        Choice(s.units == ByteUnits.DECIMAL, "Мегабайты — МБ, по 1000", { onChange { it.copy(units = ByteUnits.DECIMAL) } }, "как пишут на упаковке дисков")
        Choice(s.units == ByteUnits.BINARY, "Мебибайты — МиБ, по 1024", { onChange { it.copy(units = ByteUnits.BINARY) } }, "как считают терминал и Linux")
    }
}

@Composable
private fun NetworkTab(s: UiSettings, keyDns: List<String>, facts: AppFacts, onChange: ((UiSettings) -> UiSettings) -> Unit) {
    SettingsGroup("Маршрутизация", "Какие сайты и приложения идут через VPN, а какие мимо него. Действует со следующего подключения.") {
        RoutingEditor(s.routing, { change -> onChange { it.copy(routing = change(it.routing)) } }, facts.strictPrivateDns)
    }
    SettingsGroup(
        "Проверка соединения",
        "Как часто, пока VPN включён, проверять, что через туннель проходит трафик. Если проверка не удалась два раза подряд, на главном экране появится предупреждение.",
    ) { RecheckChoices(s.recheckSec) { sec -> onChange { it.copy(recheckSec = sec) } } }
    SettingsGroup("DNS", "Какие серверы система спрашивает об адресах сайтов, пока VPN включён. Действует со следующего подключения.") {
        DnsFields(s.dnsCustom, keyDns) { servers -> onChange { it.copy(dnsCustom = servers) } }
    }
}

/** Presets plus «Свой интервал»: a number of seconds, saved only while it is within bounds. */
@Composable
private fun RecheckChoices(value: Int, onChange: (Int) -> Unit) {
    val preset = value in RECHECK_PRESETS
    var own by rememberSaveable { mutableStateOf(!preset) }
    var draft by rememberSaveable { mutableStateOf(if (preset) "" else value.toString()) }
    val bad = own && draft.isNotBlank() && !validRecheck(draft.toIntOrNull() ?: -1) || own && draft.toIntOrNull() == 0
    RECHECK_ORDER.forEach { sec -> Choice(!own && value == sec, RECHECK_LABELS.getValue(sec), { own = false; onChange(sec) }) }
    Choice(own, "Свой интервал", { own = true })
    if (own) {
        SenTextField(
            value = draft,
            onValueChange = { text ->
                val digits = text.filter(Char::isDigit).take(4)
                draft = digits
                val n = digits.toIntOrNull()
                if (n != null && n != 0 && validRecheck(n)) onChange(n)
            },
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
            label = "Секунд, от $RECHECK_MIN до $RECHECK_MAX",
            mono = true,
            error = bad,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}

private fun sameList(a: List<String>, b: List<String>) = a.size == b.size && a.indices.all { a[it] == b[it] }

/**
 * Primary and secondary resolver, filled with the current key's DNS until the user types their own. Saved only once
 * every filled field is a valid IP; matching the key (or clearing both) saves nothing, so every server keeps using the DNS from its own key.
 */
@Composable
private fun DnsFields(custom: List<String>, keyDns: List<String>, onSave: (List<String>) -> Unit) {
    val initial = custom.ifEmpty { keyDns }
    var first by rememberSaveable(keyDns) { mutableStateOf(initial.getOrElse(0) { "" }) }
    var second by rememberSaveable(keyDns) { mutableStateOf(initial.getOrElse(1) { "" }) }
    fun save(a: String, b: String) {
        first = a; second = b
        val values = listOf(a, b).map { it.trim() }.filter { it.isNotEmpty() }
        if (!values.all(::isIpAddress)) return
        onSave(if (values.isNotEmpty() && !sameList(values, keyDns.take(2))) values else emptyList())
    }
    val filled = listOf(first, second).map { it.trim() }.filter { it.isNotEmpty() }
    val own = filled.isNotEmpty() && !sameList(filled, keyDns.take(2))
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(Triple("Основной", first, "1.1.1.1"), Triple("Дополнительный", second, "необязательно")).forEachIndexed { i, (label, value, hint) ->
            val invalid = value.trim().isNotEmpty() && !isIpAddress(value.trim())
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SenTextField(
                    value = value,
                    onValueChange = { if (i == 0) save(it, second) else save(first, it) },
                    label = label,
                    placeholder = hint,
                    mono = true,
                    error = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                )
                if (invalid) Text("Не похоже на IP-адрес", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        if (own && keyDns.isNotEmpty()) SenButton("Вернуть из ключа", { save(keyDns.getOrElse(0) { "" }, keyDns.getOrElse(1) { "" }) }, variant = BtnVariant.Tonal)
    }
}

@Composable
private fun AppTab(facts: AppFacts, units: ByteUnits, update: UpdateUi?, onOpenVpnSettings: () -> Unit, onAskNotifications: () -> Unit, onAllowBackground: () -> Unit) {
    SettingsGroup("О SenAWG", "Простой VPN-клиент AmneziaWG для проекта SenAmnesia.") {
        // The desktop's «Ядро» / «Версия приложения»: the name over its value, on the title's left edge.
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Ядро", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.sen.onSurfaceMuted)
            Text(facts.engine, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp), fontFamily = Mono)
            Text("Версия приложения", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.sen.onSurfaceMuted)
            Text(facts.version, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp), fontFamily = Mono)
        }
    }
    if (update != null) UpdateCard(update, facts.version, units)
    // One card for all that keeps the VPN up: what is set up and what is not, each a tick or an empty circle, and beside what is not yet, the way to where it is set.
    SettingsGroup("Постоянная работа", "Чтобы VPN не обрывался в фоне, сам подключался после перезагрузки и трафик не уходил мимо него.") {
        CheckRow(
            facts.batteryUnrestricted, "Без ограничений экономии заряда",
            if (facts.batteryUnrestricted) "VPN не отключится в фоне, а ключи sen:// обновляются, пока приложение закрыто."
            else "Экономия заряда может остановить SenAWG в фоне: VPN оборвётся, а ключи sen:// перестанут обновляться.",
            "Настройки экономии заряда" to onAllowBackground,
        )
        CheckRow(facts.alwaysOn, "Постоянный VPN", "После перезагрузки телефона SenAWG подключится сам, к последнему серверу.", "Настройки VPN" to onOpenVpnSettings)
        CheckRow(facts.lockdown, "Блокировать соединения без VPN", "Пока VPN не подключён, интернета нет — ничего не уйдёт мимо него.", "Настройки VPN" to onOpenVpnSettings)
        if (facts.canAskNotifications) {
            CheckRow(
                facts.notificationsGranted, "Уведомления",
                "Пока VPN включён, Android показывает его уведомлением с кнопкой «Отключить»." + if (facts.notificationsGranted) "" else " Без разрешения оно скрыто, но VPN работает.",
                "Настройки уведомлений" to onAskNotifications,
            )
        }
    }
}
