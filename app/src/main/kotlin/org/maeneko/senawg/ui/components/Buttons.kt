package org.maeneko.senawg.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.sen

/** Filled = main action, tonal = secondary, danger = outline only, text = no background. */
enum class BtnVariant { Filled, Tonal, Danger, Text }

/**
 * The metrics of a main button, as Google's own: a 48dp pill, 24dp on a side, an 18dp glyph standing 8dp off the
 * label. A glyph takes 16dp on its own side instead (M3's own rule), so the words still end on the 24dp line.
 */
private val BtnHeight = 48.dp
private val BtnIcon = 18.dp
private val BtnGap = 8.dp

private fun btnPadding(leading: Boolean, trailing: Boolean) = PaddingValues(
    start = if (leading) 16.dp else 24.dp,
    end = if (trailing) 16.dp else 24.dp,
)

/** A text button is M3's own: 40dp, 12dp on a side — it sits inside a card, not beside one; its touch target is still 48. */
private val TextBtnHeight = 40.dp
private val TextBtnPadding = PaddingValues(horizontal = 12.dp)

@Composable
fun SenButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: BtnVariant = BtnVariant.Filled,
    icon: SenIcon? = null,
    enabled: Boolean = true,
    block: Boolean = false,
    /** After the text: where pressing it leads («Продвинутые ›»). */
    trailingIcon: SenIcon? = null,
) {
    val textOnly = variant == BtnVariant.Text
    val minHeight = if (textOnly) TextBtnHeight else BtnHeight
    val padding = if (textOnly) TextBtnPadding else btnPadding(icon != null, trailingIcon != null)
    val m = (if (block) modifier.fillMaxWidth() else modifier).heightIn(min = minHeight)
    val content: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(BtnGap), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            if (icon != null) SenIconImage(icon, size = BtnIcon)
            Text(
                text, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (trailingIcon != null) SenIconImage(trailingIcon, size = BtnIcon)
        }
    }
    when (variant) {
        BtnVariant.Filled -> Button(onClick, m, enabled, shape = PillShape, contentPadding = padding, content = { content() })
        BtnVariant.Tonal -> FilledTonalButton(
            onClick, m, enabled, shape = PillShape, contentPadding = padding,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
            content = { content() },
        )
        BtnVariant.Danger -> OutlinedButton(
            onClick, m, enabled, shape = PillShape, contentPadding = padding,
            border = BorderStroke(1.dp, MaterialTheme.sen.dangerOutline),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.sen.dangerText),
            content = { content() },
        )
        BtnVariant.Text -> TextButton(onClick, m, enabled, shape = PillShape, contentPadding = padding, content = { content() })
    }
}

@Composable
fun SenIconButton(
    icon: SenIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(48.dp).semantics { contentDescription = label },
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = tint ?: if (danger) MaterialTheme.sen.dangerText else MaterialTheme.colorScheme.onSurface,
            disabledContentColor = (tint ?: MaterialTheme.colorScheme.onSurface).copy(alpha = 0.38f),
        ),
    ) { SenIconImage(icon, size = 24.dp, tint = if (enabled) (tint ?: if (danger) MaterialTheme.sen.dangerText else MaterialTheme.colorScheme.onSurface) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)) }
}
