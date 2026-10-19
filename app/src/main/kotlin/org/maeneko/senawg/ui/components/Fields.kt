package org.maeneko.senawg.ui.components

import androidx.compose.foundation.BorderStroke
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
                textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = keyboardOptions,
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
