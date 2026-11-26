package org.maeneko.senawg.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.ui.JsonResult
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.SenDimens
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

/**
 * The routing as JSON, monospaced and wrapped: no gutter of numbers to keep in step with the lines — a refusal puts the
 * caret where it broke and takes the line whole instead.
 */
@Composable
fun JsonEditor(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(16.dp)
    val border = when {
        focused -> primary
        else -> MaterialTheme.sen.outline
    }
    val selection = remember(primary) { TextSelectionColors(handleColor = primary, backgroundColor = primary.copy(alpha = 0.24f)) }
    Box(
        modifier.heightIn(min = 160.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape).background(MaterialTheme.sen.surfaceBright)
            .border(BorderStroke(if (focused) 2.dp else 1.dp, border), shape),
    ) {
        CompositionLocalProvider(LocalTextSelectionColors provides selection) {
            BasicTextField(
                value,
                onChange,
                Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp)
                    .onFocusChanged { focused = it.isFocused },
                enabled = enabled,
                textStyle = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(primary),
                // JSON is typed, not written: no autocorrect, no capital letters, Enter is another line.
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                ),
            )
        }
    }
}

/** The refusal under the editor: the phrase, and the place the caret went to. */
@Composable
fun ProblemCard(problem: JsonResult.Err?, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        problem != null,
        modifier,
        enter = expandVertically(SenMotion.fastSpatial()) + fadeIn(SenMotion.fastEffects()),
        exit = shrinkVertically(SenMotion.fastSpatial()) + fadeOut(SenMotion.fastEffects()),
    ) {
        val shown = problem ?: return@AnimatedVisibility
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(shown.message, style = MaterialTheme.typography.bodySmall)
                if (shown.line != null && shown.column != null) Text(
                    "строка ${shown.line}, символ ${shown.column}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = Mono),
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                )
            }
        }
    }
}

/** «изменено»: the draft differs from what is saved, so «Применить» and «Откатить» have something to do. */
@Composable
fun DirtyPill(modifier: Modifier = Modifier) {
    Surface(
        modifier.height(24.dp),
        shape = PillShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text("изменено", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium), maxLines = 1)
        }
    }
}

/** One of the five actions of «Продвинутый»: a square, and its name under it. */
private data class Tile(val icon: SenIcon, val label: String, val enabled: Boolean, val onClick: () -> Unit)

/**
 * Apply, roll back, export, import, load a file — five squares in one row, the main one filled. The labels shrink rather
 * than wrap: the bar must stay one line high, or the editor loses the room it is for.
 */
@Composable
fun ActionTileBar(
    canApply: Boolean,
    canRollback: Boolean,
    canExport: Boolean,
    canImport: Boolean,
    canFile: Boolean,
    onApply: () -> Unit,
    onRollback: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tiles = listOf(
        Tile(SenIcon.Check, "Применить", canApply, onApply),
        Tile(SenIcon.Undo, "Откатить", canRollback, onRollback),
        Tile(SenIcon.Export, "Экспорт", canExport, onExport),
        Tile(SenIcon.Import, "Импорт", canImport, onImport),
        Tile(SenIcon.Download, "Файл", canFile, onFile),
    )
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tiles.forEachIndexed { index, tile ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                SquareAction(
                    tile.icon, tile.label, tile.onClick,
                    style = if (index == 0) SquareStyle.Primary else SquareStyle.Tonal,
                    enabled = tile.enabled,
                )
                Text(
                    tile.label,
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = labelSize(tile.label)),
                    color = if (tile.enabled) MaterialTheme.sen.onSurfaceMuted else MaterialTheme.sen.onSurfaceMuted.copy(alpha = 0.6f),
                    maxLines = 1, softWrap = false, textAlign = TextAlign.Center, overflow = TextOverflow.Visible,
                )
            }
        }
    }
}

/** A 62 dp column holds «Применить» at 12 sp only with a little air left: the longest names step down instead of wrapping. */
private fun labelSize(label: String) = when {
    label.length <= 7 -> 12.sp
    label.length <= 9 -> 11.sp
    else -> 10.sp
}
