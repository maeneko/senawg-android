package org.maeneko.senawg.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.ui.theme.SenDimens
import org.maeneko.senawg.ui.theme.sen

/** A dialog in the desktop's shape: the bright card, a title, the content, and the buttons — secondary first, the main action last. */
@Composable
fun SenDialog(title: String, onClose: () -> Unit, actions: @Composable () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(
            Modifier.padding(horizontal = 24.dp, vertical = 24.dp).widthIn(max = 480.dp).fillMaxWidth(),
            shape = RoundedCornerShape(SenDimens.cardCorner),
            color = MaterialTheme.sen.surfaceBright,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
                // The actions keep their whole words: a pair too wide for a 360dp phone (a numbered «Отвязать (15)», a
                // price in «Пополнить на … ₽») wraps onto a second line, as M3's own dialogs do, instead of cutting the label.
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { actions() }
            }
        }
    }
}

/**
 * One ramp for every settings row: the label, then the muted line under it. Cards, radios, switches and the
 * list rows all come through here, so a stack of them cannot drift into different sizes.
 */
@Composable
fun RowLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun RowHint(text: String, modifier: Modifier = Modifier, mono: Boolean = false) {
    Text(
        text, modifier,
        // A hint often wraps to two or three lines; at the body's own 16sp leading those lines sat on each other,
        // so the leading is opened to the desktop's 1.45 and the paragraph reads as a paragraph.
        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
        color = MaterialTheme.sen.onSurfaceMuted,
        fontFamily = if (mono) Mono else null,
    )
}

/** A run of lines that share one ground — a row and the slider under it, one under another without a seam. */
@Composable
fun CardCell(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), content = content)
}

/** A row draws straight into its card: one ground for the whole section. */
@Composable
private fun rowGround(content: @Composable () -> Unit) {
    content()
}

/**
 * A card: one ground for the lines inside it, rounded at the card's own corner and held by a hairline, so a stack
 * of cards reads as sheets on the page rather than as slabs cut out of the picture behind them.
 */
@Composable
fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.material3.Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SenDimens.cardCorner),
        color = MaterialTheme.sen.surfaceBright,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/**
 * A section's name, set above its card rather than inside it, as the system's own settings do: small, in the
 * accent, off the card's edge. The card then holds nothing but rows, so a row always starts on the same line
 * whatever the section is called.
 */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = SenDimens.rowPadding, end = SenDimens.rowPadding, bottom = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

/**
 * A section of settings: its name above the card, then the card with an optional hint and its controls.
 */
@Composable
fun SettingsGroup(title: String, hint: String? = null, modifier: Modifier = Modifier, ground: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        GroupTitle(title)
        SettingsCard { SettingsGroupBody(hint = hint, content = content) }
    }
}

/**
 * A section's insides on a ground the caller owns — a whole card, or one half of [SeamHalf] — so a seam stack keeps
 * the same title and row rhythm as every other card.
 */
@Composable
fun SettingsGroupBody(title: String? = null, hint: String? = null, content: @Composable ColumnScope.() -> Unit) {
    // No air of its own: the section's name now sits above the card, so the rows carry all the padding — a card
    // is then exactly as tall as its rows, with the same 12dp above the first and below the last.
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = SenDimens.rowPadding))
        // A hint is the card's first line rather than a row, so it takes the card's own breath above — without it
        // the paragraph sat flush against the top edge and the card looked cut off.
        if (hint != null) RowHint(hint, Modifier.padding(start = SenDimens.rowPadding, end = SenDimens.rowPadding, top = 12.dp))
        content()
    }
}

/**
 * One half of a seam stack: a card that rounds only its outer edge, so two halves read as one card parted by the
 * page showing through a 2dp seam.
 */
@Composable
fun SeamHalf(top: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val corner = SenDimens.cardCorner
    val shape = if (top) {
        RoundedCornerShape(topStart = corner, topEnd = corner)
    } else {
        RoundedCornerShape(bottomStart = corner, bottomEnd = corner)
    }
    androidx.compose.material3.Surface(
        modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.sen.surfaceBright,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** One radio row: the label, and under it a muted line saying what it looks like. */
@Composable
fun Choice(selected: Boolean, label: String, onSelect: () -> Unit, hint: String? = null, mono: Boolean = false, enabled: Boolean = true) {
    rowGround {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (hint == null) SenDimens.rowMin else SenDimens.tile + SenDimens.rowVPad * 2).clip(MaterialTheme.shapes.small).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect).padding(horizontal = SenDimens.rowPadding, vertical = SenDimens.rowVPad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The label leads, the mark trails: every row in a card then starts on the card's own edge, under its title,
            // instead of being pushed right by the control (the desktop's indented radio is a window-only habit).
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RowLabel(label)
                if (hint != null) RowHint(hint, mono = mono)
            }
            RadioButton(selected, onClick = null, modifier = Modifier.padding(start = 16.dp).size(20.dp), enabled = enabled)
        }
    }
}

/**
 * One item of a checklist: a green tick when it is done, an empty circle when it is not (or the system does not say), the label
 * and a muted line under it.
 */
@Composable
fun CheckRow(done: Boolean?, label: String, hint: String? = null, action: Pair<String, () -> Unit>? = null) {
    rowGround { CheckRowBody(done, label, hint, action) }
}

/** The row itself, on whatever ground [rowGround] handed it. */
@Composable
private fun CheckRowBody(done: Boolean?, label: String, hint: String?, action: Pair<String, () -> Unit>?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (hint == null) SenDimens.rowMin else SenDimens.tile + SenDimens.rowVPad * 2).padding(horizontal = SenDimens.rowPadding, vertical = SenDimens.rowVPad)
            .semantics(mergeDescendants = true) { stateDescription = if (done == true) "сделано" else "не сделано" },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (done == true) MaterialTheme.colorScheme.onSurface else MaterialTheme.sen.onSurfaceMuted)
            if (hint != null) RowHint(hint)
        }
        // Done reads as one big badge in the button's own place: the row has nothing left to open, and a small tick
        // beside an empty 48dp slot looked like a hole rather than a finished row.
        if (done == true) {
            Box(
                Modifier.size(48.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).background(MaterialTheme.sen.okBg),
                contentAlignment = Alignment.Center,
            ) {
                SenIconImage(SenIcon.Check, size = 24.dp, tint = MaterialTheme.sen.okFg)
            }
        } else {
            // The mark trails, as the radio and the switch do: every row's text then starts on the card's own edge.
            Box(Modifier.padding(start = 16.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(20.dp).border(2.dp, MaterialTheme.sen.outline, CircleShape))
            }
            // Where the thing is set: a square button on the right, named for what it opens — only while it is still to do.
            // The slot stays even with nothing to open, so every mark in the card stands in one column instead of
            // the last row's mark sliding out to the card's edge.
            if (action != null) {
                androidx.compose.material3.Surface(
                    onClick = action.second,
                    modifier = Modifier.size(48.dp).semantics { contentDescription = action.first },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) { SenIconImage(SenIcon.Forward, size = 24.dp) }
                }
            } else {
                Box(Modifier.size(48.dp))
            }
        }
    }
}

/**
 * A switch with its label and hint: the switch first, as the desktop's `.choice` has it. A greyed switch keeps
 * [onDisabledClick] so a tap can still tell why it is greyed, instead of dying silently under the finger.
 */
@Composable
fun SwitchRow(checked: Boolean, label: String, onChange: (Boolean) -> Unit, hint: String? = null, enabled: Boolean = true, onDisabledClick: (() -> Unit)? = null) {
    rowGround {
        // A disabled switch swallows the tap in silence, so the greyed row swaps the toggle for a plain click and
        // keeps announcing itself as a switch (off, disabled) to the screen reader.
        val action = when {
            enabled -> Modifier.toggleable(checked, enabled = true, role = Role.Switch, onValueChange = onChange)
            onDisabledClick != null -> Modifier
                .semantics { role = Role.Switch; toggleableState = ToggleableState(checked) }
                .clickable(onClick = onDisabledClick)
            else -> Modifier
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (hint == null) SenDimens.rowMin else SenDimens.tile + SenDimens.rowVPad * 2).clip(MaterialTheme.shapes.small)
                .then(action).padding(horizontal = SenDimens.rowPadding, vertical = SenDimens.rowVPad),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RowLabel(label)
                if (hint != null) RowHint(hint)
            }
            Switch(checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

/** The desktop's pill-shaped segmented switch (a few labels, one chosen). */
@Composable
fun Segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, scrollable: Boolean = false, fill: Boolean = true, enabled: Boolean = true) {
    androidx.compose.material3.Surface(if (fill) modifier.fillMaxWidth() else modifier, shape = org.maeneko.senawg.ui.theme.PillShape, color = MaterialTheme.colorScheme.surfaceContainer) {
        // Many or long labels keep their own width and the row scrolls, as the desktop's tab bar does; a few share the width.
        val row = if (scrollable) Modifier.padding(3.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier.padding(3.dp)
        Row(row, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                androidx.compose.material3.Surface(
                    (if (scrollable || !fill) Modifier else Modifier.weight(1f)).heightIn(min = 40.dp).selectable(on, enabled = enabled, role = Role.Tab) { onSelect(i) },
                    shape = org.maeneko.senawg.ui.theme.PillShape,
                    color = if (on) MaterialTheme.sen.surfaceBright else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.sen.navText,
                ) {
                    Row(Modifier.padding(horizontal = if (scrollable || !fill) 14.dp else 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal), maxLines = 1)
                    }
                }
            }
        }
    }
}

/** How often a dragged slider hands its value on: the finger may run at 120 Hz, the screen behind it need not. */
private const val SLIDER_EMIT_MS = 100L

/**
 * The rail of every slider in the app, drawn to the Material 3 guideline: a 16dp track rounded 8dp on its outer ends,
 * 6dp of air either side of the 4x44dp handle, the ends facing the handle squared to 2dp, and a 4dp stop for every
 * preset — a hole in the walked run, a primary dot on the rest. [fraction] is the handle's place from 0 to 1 and
 * [stops] the number of even segments (0 for a continuous rail, which has no stops at all).
 */
@Composable
fun SenSliderTrack(fraction: Float, stops: Int = 0) {
    val scheme = MaterialTheme.colorScheme
    val active = scheme.primary
    val railColor = scheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        val railH = 16.dp.toPx(); val handleW = 4.dp.toPx(); val handleH = 44.dp.toPx(); val gap = 6.dp.toPx()
        val outer = CornerRadius(railH / 2f); val inner = CornerRadius(2.dp.toPx())
        val cy = size.height / 2f; val top = cy - railH / 2f
        val walked = handleW / 2f + (size.width - handleW) * fraction.coerceIn(0f, 1f)
        val activeEnd = (walked - handleW / 2f - gap).coerceAtLeast(0f)
        val restStart = (walked + handleW / 2f + gap).coerceAtMost(size.width)
        fun rail(left: Float, right: Float, leftInside: Boolean, rightInside: Boolean) = Path().apply {
            addRoundRect(
                RoundRect(
                    left = left, top = top, right = right, bottom = top + railH,
                    topLeftCornerRadius = if (leftInside) inner else outer,
                    bottomLeftCornerRadius = if (leftInside) inner else outer,
                    topRightCornerRadius = if (rightInside) inner else outer,
                    bottomRightCornerRadius = if (rightInside) inner else outer,
                ),
            )
        }
        if (activeEnd > 0f) drawPath(rail(0f, activeEnd, leftInside = false, rightInside = true), active)
        if (restStart < size.width) drawPath(rail(restStart, size.width, leftInside = true, rightInside = false), railColor)
        if (stops > 1) {
            for (i in 1 until stops) {
                val x = handleW / 2f + (size.width - handleW) * (i / stops.toFloat())
                if (kotlin.math.abs(x - walked) > handleW / 2f + gap) {
                    drawCircle(if (x < walked) railColor else active, radius = 2.dp.toPx(), center = Offset(x, cy))
                }
            }
        }
        drawRoundRect(active, Offset(walked - handleW / 2f, cy - handleH / 2f), Size(handleW, handleH), CornerRadius(handleW / 2f))
    }
}

/** Where [v] sits on [range], 0 to 1: the rail's hand, so every slider reads its own numbers the same way. */
private fun sliderFraction(v: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    return if (span <= 0f) 0f else ((v - range.start) / span).coerceIn(0f, 1f)
}

/** A labelled slider with its value on the right: the wallpaper's blur, dim, fade and scale. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, valueText: String, steps: Int = 0) {
    // The thumb follows the finger on every frame; the value goes out ten times a second, and once more on release.
    // Every one of those hands a new blur to the bar behind the screen, so a change per frame would stutter.
    var live by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    val lastEmit = remember { longArrayOf(0L) }
    LaunchedEffect(value) { if (!dragging) live = value }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = SenDimens.rowPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.sen.onSurfaceMuted, fontFamily = Mono)
        }
        androidx.compose.material3.Slider(
            value = live,
            onValueChange = { v ->
                live = v
                dragging = true
                val now = System.currentTimeMillis()
                if (now - lastEmit[0] >= SLIDER_EMIT_MS) {
                    lastEmit[0] = now
                    onChange(v)
                }
            },
            onValueChangeFinished = {
                dragging = false
                onChange(live)
            },
            valueRange = range,
            steps = steps,
            thumb = {},
            track = { state -> SenSliderTrack(sliderFraction(state.value, range), if (steps > 0) steps + 1 else 0) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

/** The name and value on one muted line, the range under it: the desktop's «Плотность — 60 %». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InlineSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    valueText: String,
    enabled: Boolean = true,
) {
    var live by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    val lastEmit = remember { longArrayOf(0L) }
    LaunchedEffect(value) { if (!dragging) live = value }
    Column(
        Modifier.fillMaxWidth().padding(start = SenDimens.rowPadding, end = SenDimens.rowPadding, top = 4.dp, bottom = SenDimens.rowVPad),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        RowHint("$label — $valueText")
        androidx.compose.material3.Slider(
            value = live,
            onValueChange = { v ->
                live = v
                dragging = true
                val now = System.currentTimeMillis()
                if (now - lastEmit[0] >= SLIDER_EMIT_MS) {
                    lastEmit[0] = now
                    onChange(v)
                }
            },
            onValueChangeFinished = {
                dragging = false
                onChange(live)
            },
            valueRange = range,
            enabled = enabled,
            thumb = {},
            track = { state -> SenSliderTrack(sliderFraction(state.value, range)) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}


/** A settings row: the label (and optional hint) on the left, its control on the right — the desktop's list shape. */
@Composable
fun SettingsRow(title: String, hint: String? = null, control: @Composable () -> Unit) {
    rowGround {
        Row(
            Modifier.fillMaxWidth().heightIn(min = SenDimens.tile + SenDimens.rowVPad * 2).padding(horizontal = SenDimens.rowPadding, vertical = SenDimens.rowVPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SenDimens.rowPadding),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RowLabel(title)
                if (hint != null) RowHint(hint)
            }
            control()
        }
    }
}

/** A square icon chip: the picked one takes the accent fill, the rest a soft surface — theme, wallpaper, blur. */
@Composable
fun IconChip(icon: SenIcon, label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(SenDimens.tile).semantics { contentDescription = label; stateDescription = if (selected) "выбрано" else "не выбрано" },
        shape = RoundedCornerShape(SenDimens.tileCorner),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.sen.onSurfaceMuted,
    ) { Box(contentAlignment = Alignment.Center) { SenIconImage(icon, size = SenDimens.icon) } }
}

/** A text chip for a small choice: МБ / МиБ, presets. */
@Composable
fun TextChip(text: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 40.dp).semantics { contentDescription = text },
        shape = org.maeneko.senawg.ui.theme.PillShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.sen.onSurfaceMuted,
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** The «Единицы» button: the text sits where an icon would — a 48dp tile, the picked one filled. */
@Composable
fun UnitChip(text: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        modifier = Modifier.size(SenDimens.tile).semantics { contentDescription = text; stateDescription = if (selected) "выбрано" else "не выбрано" },
        shape = RoundedCornerShape(SenDimens.tileCorner),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.sen.onSurfaceMuted,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), fontFamily = Mono, letterSpacing = 0.2.sp, maxLines = 1)
        }
    }
}
