package org.maeneko.senawg.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

/**
 * The desktop's `.input`: a 44 dp pill on the bright surface with a hairline border (primary when focused, red when
 * wrong) and its label above it, 12 sp muted. [multiline] is the key box: a 16 dp card at least 112 dp tall.
 */
@Composable
fun SenTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    mono: Boolean = false,
    error: Boolean = false,
    readOnly: Boolean = false,
    multiline: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable BoxScope.() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val muted = MaterialTheme.sen.onSurfaceMuted
    val shape = if (multiline) RoundedCornerShape(16.dp) else PillShape
    val border = when {
        error -> MaterialTheme.colorScheme.error
        focused -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.sen.outline
    }
    val style = TextStyle(
        fontFamily = if (mono) Mono else FontFamily.Default,
        fontSize = if (multiline) 13.sp else 14.sp,
        lineHeight = if (multiline) 19.5.sp else 20.sp,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) Text(label, style = MaterialTheme.typography.labelSmall, color = muted)
        Box(
            Modifier.fillMaxWidth().then(if (multiline) Modifier.heightIn(min = 112.dp) else Modifier.height(44.dp))
                .clip(shape).background(MaterialTheme.sen.surfaceBright).border(BorderStroke(if (focused) 2.dp else 1.dp, border), shape),
        ) {
            BasicTextField(
                value, onValueChange,
                Modifier.fillMaxWidth().align(if (multiline) Alignment.TopStart else Alignment.CenterStart)
                    .padding(start = if (multiline) 16.dp else 18.dp, end = if (multiline) 52.dp else 18.dp, top = if (multiline) 14.dp else 0.dp, bottom = if (multiline) 14.dp else 0.dp)
                    .onFocusChanged { focused = it.isFocused },
                readOnly = readOnly, singleLine = !multiline, minLines = if (multiline) 4 else 1,
                textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty() && placeholder != null) Text(placeholder, style = style.copy(color = muted))
                        inner()
                    }
                },
            )
            trailing?.invoke(this)
        }
    }
}

/** One choice of a [SenSelect]: the label, and under it a muted monospaced line (an address, as in the server list). */
data class SelectOption<T>(val value: T, val label: String, val hint: String? = null)

/**
 * The desktop's `Select`: the field is an input pill with the chosen label and a chevron, the list opens over what is below it,
 * the chosen option in the primary container.
 */
@Composable
fun <T> SenSelect(value: T, options: List<SelectOption<T>>, onChange: (T) -> Unit, modifier: Modifier = Modifier, label: String? = null, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    var width by remember { mutableIntStateOf(0) }
    val turn by animateFloatAsState(if (open) 0f else 180f, tween(SenMotion.Short4, easing = SenMotion.Emphasized), label = "select-chevron")
    val selected = options.firstOrNull { it.value == value } ?: options.firstOrNull()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) Text(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.sen.onSurfaceMuted)
        Box {
            Row(
                Modifier.fillMaxWidth().height(44.dp).onSizeChanged { width = it.width }.clip(PillShape).background(MaterialTheme.sen.surfaceBright)
                    .border(BorderStroke(1.dp, if (open) MaterialTheme.colorScheme.primary else MaterialTheme.sen.outline), PillShape)
                    .clickable(enabled = enabled, role = Role.DropdownList) { open = true }.padding(start = 18.dp, end = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(selected?.label.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SenIconImage(SenIcon.Chevron, Modifier.rotate(turn), size = 18.dp, tint = MaterialTheme.sen.onSurfaceMuted)
            }
            DropdownMenu(
                open, { open = false },
                Modifier.width(with(LocalDensity.current) { width.toDp() }).heightIn(max = 264.dp).padding(horizontal = 4.dp),
                offset = DpOffset(0.dp, 4.dp),
                shape = MaterialTheme.shapes.medium,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
                shadowElevation = 3.dp,
            ) {
                options.forEach { o ->
                    val on = o.value == value
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(MaterialTheme.shapes.small)
                            .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable { open = false; onChange(o.value) }.padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    ) {
                        val fg = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                        Text(o.label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (on) FontWeight.Medium else FontWeight.Normal), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (o.hint != null) Text(o.hint, style = MaterialTheme.typography.labelSmall, fontFamily = Mono, color = if (on) fg.copy(alpha = 0.8f) else MaterialTheme.sen.onSurfaceMuted, maxLines = 1)
                    }
                }
            }
        }
    }
}
