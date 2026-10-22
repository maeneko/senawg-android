package org.maeneko.senawg.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import kotlinx.coroutines.delay
import org.maeneko.senawg.core.errors.splitErrorCode
import org.maeneko.senawg.ui.theme.sen

private const val COPIED_MS = 1500L

/**
 * An error's text, with its catalog code after it when there is one (the desktop's components/ErrorText.tsx): quiet, for
 * quoting to support; a tap copies it.
 */
@Composable
fun ErrorText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.error,
    textAlign: TextAlign? = null,
) {
    val (code, message) = splitErrorCode(text)
    val ctx = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (!copied) return@LaunchedEffect
        delay(COPIED_MS)
        copied = false
    }
    if (code == null) {
        Text(message, modifier, style = style, color = color, textAlign = textAlign)
        return
    }
    val muted = MaterialTheme.sen.onSurfaceMuted
    val shown = buildAnnotatedString {
        append(message)
        // Never split from itself, nor torn from the sentence onto a line of its own without a word before it.
        append("\u00A0\u00A0")
        withLink(LinkAnnotation.Clickable("code", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.None))) { copyToClipboard(ctx, "Код ошибки", code.id); copied = true }) {
            withStyle(SpanStyle(color = muted, fontFamily = FontFamily.Monospace, fontSize = 0.92.em, letterSpacing = 0.02.em)) {
                append(code.id.replace("-", "\u2011"))
                if (copied) append("\u00A0✓")
            }
        }
    }
    Text(shown, modifier, style = style, color = color, textAlign = textAlign)
}
