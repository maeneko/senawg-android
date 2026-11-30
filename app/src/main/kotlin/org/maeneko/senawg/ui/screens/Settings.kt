package org.maeneko.senawg.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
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
import org.maeneko.senawg.core.settings.InterfaceMode
import org.maeneko.senawg.core.settings.DohMode
import org.maeneko.senawg.core.settings.isDohUrl
import org.maeneko.senawg.core.wallpaper.DimTone
import org.maeneko.senawg.core.wallpaper.WALLPAPER_BLUR_MAX
import org.maeneko.senawg.core.wallpaper.WALLPAPER_DEFAULTS
import org.maeneko.senawg.core.wallpaper.WALLPAPER_MAX_SCALE
import org.maeneko.senawg.core.wallpaper.WallpaperState
import org.maeneko.senawg.ui.components.LocalNavInset
import org.maeneko.senawg.ui.components.SenSliderTrack
import org.maeneko.senawg.ui.components.SliderRow
import org.maeneko.senawg.ui.theme.SenDimens
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.screenMargin
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.CheckRow
import org.maeneko.senawg.ui.components.Choice
import org.maeneko.senawg.ui.components.Mono
import org.maeneko.senawg.ui.components.Segmented
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenTextField
import org.maeneko.senawg.ui.components.SettingsGroup
import org.maeneko.senawg.ui.components.SettingsGroupBody
import org.maeneko.senawg.ui.components.SeamHalf
import org.maeneko.senawg.ui.components.GroupTitle
import org.maeneko.senawg.ui.components.SettingsCard
import org.maeneko.senawg.ui.components.InlineSliderRow
import org.maeneko.senawg.ui.components.UpdateCard
import org.maeneko.senawg.ui.components.UpdateUi
import org.maeneko.senawg.ui.components.SwitchRow
import org.maeneko.senawg.ui.components.SettingsRow
import org.maeneko.senawg.ui.components.IconChip
import org.maeneko.senawg.ui.components.UnitChip
import org.maeneko.senawg.ui.components.SenDialog
import org.maeneko.senawg.ui.components.SenIcon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import org.maeneko.senawg.R
import org.maeneko.senawg.ui.components.RowHint
import org.maeneko.senawg.ui.components.SenIconImage
import org.maeneko.senawg.ui.components.rememberPageScroll
import org.maeneko.senawg.ui.theme.sen
import kotlin.math.roundToInt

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
    onAbout: () -> Unit = {},
    wallpaper: WallpaperState = WALLPAPER_DEFAULTS,
    onChangeWallpaper: ((WallpaperState) -> WallpaperState) -> Unit = {},
    onPickWallpaper: () -> Unit = {},
    onClearWallpaper: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (tab == SettingsTab.Diagnostics) {
        // The journal takes the whole height and scrolls on its own.
        LogsPanel(logs, onClearLogs, modifier.padding(start = screenMargin(), end = screenMargin(), bottom = 24.dp + LocalNavInset.current), onReport)
        return
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberPageScroll()).padding(start = screenMargin(), end = screenMargin(), bottom = 24.dp + LocalNavInset.current), verticalArrangement = Arrangement.spacedBy(SenDimens.cardGap)) {
        when (tab) {
            SettingsTab.Interface -> InterfaceTab(settings, facts, wallpaper, onChange, onChangeWallpaper, onPickWallpaper, onClearWallpaper)
            SettingsTab.Network -> NetworkTab(settings, keyDns, onChange)
            SettingsTab.App -> AppTab(facts, settings, update, onOpenVpnSettings, onAskNotifications, onAllowBackground, onAbout, onChange)
            SettingsTab.Diagnostics -> Unit
        }
    }
}

@Composable
private fun InterfaceTab(
    s: UiSettings,
    facts: AppFacts,
    wallpaper: WallpaperState,
    onChange: ((UiSettings) -> UiSettings) -> Unit,
    onChangeWallpaper: ((WallpaperState) -> WallpaperState) -> Unit,
    onPickWallpaper: () -> Unit,
    onClearWallpaper: () -> Unit,
) {
    // The desktop's order: how the interface looks, then the theme together with where its colours come from,
    // then the wallpaper and the bar's frost — each its own card, as there.
    SettingsGroup("Режим интерфейса") {
        Choice(s.interfaceMode == InterfaceMode.MODERN, "Современный", { onChange { it.copy(interfaceMode = InterfaceMode.MODERN) } })
        Choice(s.interfaceMode == InterfaceMode.LEGACY, "Легаси", { onChange { it.copy(interfaceMode = InterfaceMode.LEGACY) } })
    }
    // «Тема» and «Цвета Material You» share one card: the tiles pick light/dark, the switch below decides whether
    // the accent comes from the picture or from the brand — the same question, so one ground.
    SettingsCard {
        SettingsRow("Тема") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconChip(SenIcon.ThemeAuto, "Как в системе", s.theme == ThemeMode.SYSTEM) { onChange { it.copy(theme = ThemeMode.SYSTEM) } }
                IconChip(SenIcon.ThemeLight, "Светлая", s.theme == ThemeMode.LIGHT) { onChange { it.copy(theme = ThemeMode.LIGHT) } }
                IconChip(SenIcon.ThemeDark, "Тёмная", s.theme == ThemeMode.DARK) { onChange { it.copy(theme = ThemeMode.DARK) } }
            }
        }
        if (facts.dynamicColorAvailable) {
            // The wallpaper outranks Material You in Theme.kt: with a picture on, the accents are its own seeds, so
            // the switch would be a dead control — it stays visible with its value, greyed, and a tap says why.
            val context = LocalContext.current
            SwitchRow(
                s.dynamicColor,
                "Цвета Material You (Beta)",
                { v -> onChange { it.copy(dynamicColor = v) } },
                "Взять цвета из обоев вместо фирменного оранжевого.",
                enabled = !wallpaper.hasImage,
                onDisabledClick = { Toast.makeText(context, "Сначала отключи обои, прежде чем включить цвета Material You.", Toast.LENGTH_LONG).show() },
            )
        }
    }
    // «Обои» and «Размытие навигации» share a seam card: two halves with the page showing between them. The density
    // belongs to the frost, so it comes and goes with the tile rather than staying on the card greyed and useless.
    Column(verticalArrangement = Arrangement.spacedBy(SenDimens.seam)) {
        SeamHalf(top = true) {
            // The desktop keeps the picture's dials on the card itself, so they are here too: the row's chips pick
            // the picture and drop it, and with a picture on, the dials unfold under it — nothing opens in a sheet.
            SettingsRow("Обои", "Картинка за интерфейсом") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (wallpaper.hasImage) IconChip(SenIcon.Close, "Убрать обои", false) { onClearWallpaper() }
                    IconChip(SenIcon.Wallpaper, if (wallpaper.hasImage) "Заменить картинку" else "Выбрать картинку", wallpaper.hasImage) { onPickWallpaper() }
                }
            }
            // The dials are the picture's own: with no picture there is nothing to dial, so they fold away and the
            // card ends at the row. Their values survive the fold and come back on the next picture.
            AnimatedVisibility(
                visible = wallpaper.hasImage,
                enter = expandVertically(SenMotion.defaultSpatial()) + fadeIn(SenMotion.fastEffects()),
                exit = shrinkVertically(SenMotion.fastSpatial()) + fadeOut(SenMotion.fastEffects()),
            ) {
                Column {
                    SliderRow("Размытие", wallpaper.blur.toFloat(), 0f..WALLPAPER_BLUR_MAX.toFloat(), { v -> onChangeWallpaper { it.copy(blur = v.toInt()) } }, "${wallpaper.blur} px")
                    SliderRow("Затемнение", wallpaper.dim, 0f..1f, { v -> onChangeWallpaper { it.copy(dim = v) } }, "${(wallpaper.dim * 100).toInt()}%")
                    SettingsRow("Цвет затемнения", "Оттенок затемнения обоев") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconChip(SenIcon.ThemeAuto, "Как в теме", wallpaper.tone == DimTone.AUTO) { onChangeWallpaper { it.copy(tone = DimTone.AUTO) } }
                            IconChip(SenIcon.ThemeLight, "Светлый", wallpaper.tone == DimTone.LIGHT) { onChangeWallpaper { it.copy(tone = DimTone.LIGHT) } }
                            IconChip(SenIcon.ThemeDark, "Тёмный", wallpaper.tone == DimTone.DARK) { onChangeWallpaper { it.copy(tone = DimTone.DARK) } }
                        }
                    }
                    SliderRow("Непрозрачность интерфейса", wallpaper.fade, 0.2f..1f, { v -> onChangeWallpaper { it.copy(fade = v) } }, "${(wallpaper.fade * 100).toInt()}%")
                    SliderRow("Масштаб", wallpaper.scale, 1f..WALLPAPER_MAX_SCALE, { v -> onChangeWallpaper { it.copy(scale = v) } }, "×" + String.format(java.util.Locale.US, "%.1f", wallpaper.scale))
                    SwitchRow(wallpaper.grayOffline, "Чёрно-белые при отключении", { v -> onChangeWallpaper { it.copy(grayOffline = v) } }, "Пока VPN выключен, картинка обесцвечена.")
                }
            }
        }
        SeamHalf(top = false) {
            SettingsRow("Размытие навигации") {
                IconChip(SenIcon.Blur, "Размытие навигации", s.navBlurOn) { onChange { it.copy(navBlurOn = !it.navBlurOn) } }
            }
            // The density is the frost's own dial: with the tile off there is nothing to make denser, so the row
            // folds away and the card ends at the toggle. It keeps its value and unfolds back on the next tap.
            AnimatedVisibility(
                visible = s.navBlurOn,
                enter = expandVertically(SenMotion.defaultSpatial()) + fadeIn(SenMotion.fastEffects()),
                exit = shrinkVertically(SenMotion.fastSpatial()) + fadeOut(SenMotion.fastEffects()),
            ) {
                InlineSliderRow(
                    label = "Плотность",
                    value = s.navBlur.toFloat(),
                    range = 0f..30f,
                    onChange = { v -> onChange { it.copy(navBlur = v.roundToInt()) } },
                    valueText = "${(s.navBlur / 30f * 100).roundToInt()} %",
                )
            }
        }
    }
    // The desktop's «wall-stack»: «Расход интернета» and «Единицы» share a seam card, its title and its four rows
    // on the same ground. The title and the stack are one block, exactly as SettingsGroup makes them, so the page's
    // cardGap falls above the title and only the title's own 6dp sits between it and its card.
    Column {
        GroupTitle("Расход интернета")
        Column(verticalArrangement = Arrangement.spacedBy(SenDimens.seam)) {
            SeamHalf(top = true) {
                SettingsGroupBody {
                    Choice(s.traffic == TrafficView.TOTAL, "Сколько потрачено всего", { onChange { it.copy(traffic = TrafficView.TOTAL) } }, "потрачено ${formatBytes(RX + TX, s.units)}", mono = true)
                    Choice(s.traffic == TrafficView.SPLIT, "Отдельно скачано и отправлено", { onChange { it.copy(traffic = TrafficView.SPLIT) } }, "↓ ${formatBytes(RX, s.units)}   ↑ ${formatBytes(TX, s.units)}", mono = true)
                    Choice(s.traffic == TrafficView.HIDDEN, "Не показывать", { onChange { it.copy(traffic = TrafficView.HIDDEN) } })
                }
            }
            SeamHalf(top = false) {
                // The desktop's `.wall-head` brings 12px back to the card's 12px, so the title, its caption and the
                // buttons all close on the same 24dp line as the section titles above.
                SettingsRow("Единицы", if (s.units == ByteUnits.DECIMAL) "МБ, по 1000" else "МиБ, по 1024") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        UnitChip("МБ", s.units == ByteUnits.DECIMAL) { onChange { it.copy(units = ByteUnits.DECIMAL) } }
                        UnitChip("МиБ", s.units == ByteUnits.BINARY) { onChange { it.copy(units = ByteUnits.BINARY) } }
                    }
                }
            }
        }
    }
}

// Routing is not here: it opens in a sheet from the chip under the ring on the main screen.
@Composable
private fun NetworkTab(s: UiSettings, keyDns: List<String>, onChange: ((UiSettings) -> UiSettings) -> Unit) {
    SettingsGroup(
        "Проверка соединения",
        "Как часто, пока VPN включён, проверять, что через туннель проходит трафик. Две проверки подряд не удались — на главном появится предупреждение.",
        ground = true,
    ) { RecheckControl(s.recheckSec) { sec -> onChange { it.copy(recheckSec = sec) } } }
    SettingsGroup("DNS", ground = true) {
        var dohTab by rememberSaveable { mutableStateOf(s.doh != DohMode.OFF) }
        // The tabs are the card's first row rather than a row of their own, so they take the card's usual
        // 12dp breath above them; the fields below keep their own inset.
        Segmented(listOf("DNS", "DoH"), if (dohTab) 1 else 0, { dohTab = it == 1 }, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp))
        if (dohTab) {
            DohFields(s.doh, s.dohUrl, { mode -> onChange { it.copy(doh = mode) } }, { url -> onChange { it.copy(dohUrl = url) } })
        } else {
            DnsFields(s.dnsCustom, keyDns) { servers -> onChange { it.copy(dnsCustom = servers) } }
        }
    }
}

/**
 * The presets as a marked slider, and the custom interval as the rail's own last stop: bring the handle all the way
 * to the end and the field for one's own seconds opens under it, so the odd value lives with the dial that sets it
 * instead of behind a button. Dragging back onto a preset puts the field away again.
 */
@OptIn(ExperimentalMaterial3Api::class) // the slider's own thumb and track slots
@Composable
private fun RecheckControl(value: Int, onChange: (Int) -> Unit) {
    val presets = RECHECK_ORDER
    val ownStop = presets.size
    var own by rememberSaveable { mutableStateOf(value !in presets) }
    val idx = if (own) ownStop else presets.indexOf(value).coerceAtLeast(0)
    // The thumb follows the finger between the marks and settles onto one when let go: a stepped slider
    // jumps a whole preset under the finger, which reads as a stutter rather than a choice.
    var live by remember { mutableFloatStateOf(idx.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(idx, dragging) { if (!dragging) live = idx.toFloat() }
    val shown by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (dragging) live else idx.toFloat(),
        animationSpec = if (dragging) androidx.compose.animation.core.snap() else SenMotion.fastSpatial(),
        label = "recheck",
    )
    // The position reads as the slider's own caption, as on the desktop: muted, with the air of a row above it.
    val caption = if (own) {
        if (value !in presets && value != 0) "Свой интервал — $value с" else "Свой интервал"
    } else {
        RECHECK_LABELS.getValue(presets[idx])
    }
    Text(
        caption,
        Modifier.padding(start = SenDimens.rowPadding, end = SenDimens.rowPadding, top = 12.dp, bottom = 2.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.sen.onSurfaceMuted,
    )
    androidx.compose.material3.Slider(
        value = shown,
        onValueChange = { v ->
            live = v
            dragging = true
            val stop = v.roundToInt().coerceIn(0, ownStop)
            if (stop == ownStop) {
                own = true
            } else {
                own = false
                onChange(presets[stop])
            }
        },
        onValueChangeFinished = { dragging = false },
        valueRange = 0f..ownStop.toFloat(),
        // The presets and the custom stop are the rail's marks; the ends are its own caps.
        steps = ownStop - 1,
        modifier = Modifier.padding(horizontal = SenDimens.rowPadding),
        // The rail and its handle are drawn as the desktop draws them, not as M3 does: the M3 thumb stands
        // half its width outside a thin track, which on the phone read as a scrollbar dropped beside it.
        thumb = {},
        track = { SenSliderTrack(shown / ownStop, ownStop) },
    )
    // The field opens with the card rather than landing on it: the rail's end is a stop like the others, so coming
    // to it unfolds the box on the same spring the sections use, and dragging away folds it back.
    AnimatedVisibility(
        visible = own,
        enter = expandVertically(SenMotion.defaultSpatial()) + fadeIn(SenMotion.fastEffects()),
        exit = shrinkVertically(SenMotion.fastSpatial()) + fadeOut(SenMotion.fastEffects()),
    ) {
        var draft by rememberSaveable { mutableStateOf(if (value != 0 && validRecheck(value) && value !in presets) value.toString() else "") }
        val bad = draft.isNotBlank() && !validRecheck(draft.toIntOrNull() ?: -1)
        SenTextField(
            value = draft,
            onValueChange = { text ->
                val digits = text.filter(Char::isDigit).take(4)
                draft = digits
                val n = digits.toIntOrNull()
                if (n != null && n != 0 && validRecheck(n)) onChange(n)
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = SenDimens.rowPadding, vertical = 4.dp),
            placeholder = "(от $RECHECK_MIN до $RECHECK_MAX, в секундах)",
            mono = true,
            error = bad,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}

/**
 * The recheck rail in M3's numbers: a 16dp track with 8dp caps, 6dp of air between the track and the handle on
 * both sides, and the ends that face that gap squared to 2dp (`trackInsideCornerSize`), a 4dp stop dot per preset
 * — read as a hole in the walked run and as a dot on the rest — and a 4×44dp pill of a handle that snaps to the
 * nearest stop. Slightly different from the desktop, which draws the hand right up to the handle: on the phone
 * the gap is what keeps the thumb from merging with the bar it rides.
 */

/** The DoH side of the DNS card: off, Cloudflare, or the user's own https:// endpoint. */
@Composable
private fun DohFields(doh: DohMode, url: String, onMode: (DohMode) -> Unit, onUrl: (String) -> Unit) {
    var draft by rememberSaveable { mutableStateOf(url) }
    val custom = doh == DohMode.CUSTOM
    val invalid = custom && draft.isNotBlank() && !isDohUrl(draft)
    Choice(doh == DohMode.OFF, "Как обычно", { onMode(DohMode.OFF) }, "системный резолвер")
    Choice(doh == DohMode.CLOUDFLARE, "DoH, Cloudflare", { onMode(DohMode.CLOUDFLARE) }, "1.1.1.1")
    Choice(custom, "Своя ссылка", { onMode(DohMode.CUSTOM) })
    if (custom) {
        SenTextField(
            value = draft,
            onValueChange = { draft = it.trim(); if (isDohUrl(draft)) onUrl(draft) },
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
            label = "https://…",
            mono = true,
            error = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        )
        if (invalid) Text("Нужен полный https:// URL", Modifier.padding(horizontal = SenDimens.rowPadding), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
private fun AppTab(
    facts: AppFacts,
    s: UiSettings,
    update: UpdateUi?,
    onOpenVpnSettings: () -> Unit,
    onAskNotifications: () -> Unit,
    onAllowBackground: () -> Unit,
    onAbout: () -> Unit,
    onChange: ((UiSettings) -> UiSettings) -> Unit,
) {
    if (update != null) UpdateCard(update, facts.version, s.units)
    // One card for all that keeps the VPN up: what is set up and what is not, each a tick or an empty circle, and beside what is not yet, the way to where it is set.
    SettingsGroup("Разрешения") {
        CheckRow(
            facts.batteryUnrestricted, "Без ограничений экономии заряда",
            if (facts.batteryUnrestricted) "VPN не оборвётся в фоне."
            else "Система может остановить VPN в фоне.",
            "Настройки экономии заряда" to onAllowBackground,
        )
        CheckRow(facts.alwaysOn, "Постоянный VPN", "Подключаться сам после перезагрузки.", "Настройки VPN" to onOpenVpnSettings)
        CheckRow(facts.lockdown, "Блокировать соединения без VPN", "Без VPN интернета нет.", "Настройки VPN" to onOpenVpnSettings)
        if (facts.canAskNotifications) {
            CheckRow(
                facts.notificationsGranted, "Уведомления",
                "Android покажет VPN в шторке." + if (facts.notificationsGranted) "" else " Без разрешения уведомления нет.",
                "Настройки уведомлений" to onAskNotifications,
            )
        }
        // The switch is the app's own wish; the permission above decides whether the system lets the notices through.
        SwitchRow(
            s.accountNotifications,
            "Уведомления об оплате и ключе",
            { on -> onChange { it.copy(accountNotifications = on) } },
            "Важное о подписке и ключах, когда приложение закрыто.",
        )
    }
    // A tap on the card does nothing to it — no ripple, nothing moves; only the note below the page says hello.
    val open = LocalUriHandler.current
    SettingsCard(Modifier.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onAbout)) {
        // The card's own air, not a group's title padding: its head is the title, so the mark sits as far from the
        // top edge as the link sits from the bottom one.
        Column(
            Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // The desktop's head: the mark, then the name with its joke, and the links pushed to the right edge.
            Row(
                Modifier.fillMaxWidth().padding(start = SenDimens.rowPadding, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.logo), contentDescription = null, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text("О SenAWG", style = MaterialTheme.typography.bodyLarge)
                    RowHint("Это как AmneziaVPN, но от меня :P.")
                }
                AboutLink(SenIcon.GitHub, "SenAWG на GitHub") { open.openUri("https://github.com/maeneko/SenAmneziaWG") }
                AboutLink(SenIcon.Globe, "Сайт ma7neko.ru") { open.openUri("https://ma7neko.ru") }
            }
            // «Ядро» and «Версия приложения»: a name in its own column, its value beside it — a table, not two paragraphs.
            Column(Modifier.padding(horizontal = SenDimens.rowPadding), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AboutFact("Ядро", facts.engine)
                AboutFact("Версия приложения", facts.version)
            }
            Text(
                "Проект amneziawg-go",
                Modifier.padding(start = SenDimens.rowPadding).clickable { open.openUri("https://github.com/amnezia-vpn/amneziawg-go") },
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
            )
        }
    }
}

/** A round icon button of the about card: a brand mark or a globe, opening a link. */
@Composable
private fun AboutLink(icon: SenIcon, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        SenIconImage(icon, size = 20.dp, tint = MaterialTheme.colorScheme.onSurface)
        // The label lives for the screen reader: the mark and the globe are pictures, not buttons with words.
        Spacer(Modifier.semantics { contentDescription = label })
    }
}

/** One «name — value» line of the about card, the value in the mono face the desktop uses for builds. */
@Composable
private fun AboutFact(name: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            name,
            Modifier.width(136.dp),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = MaterialTheme.sen.onSurfaceMuted,
        )
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp), fontFamily = Mono)
    }
}
