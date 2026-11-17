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
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.sen

/** Filled = main action, tonal = secondary, danger = outline only, text = no background. */
enum class BtnVariant { Filled, Tonal, Danger, Text }

private val BtnPadding = PaddingValues(horizontal = 20.dp)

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
    val m = (if (block) modifier.fillMaxWidth() else modifier).heightIn(min = 40.dp)
    val content: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            if (icon != null) SenIconImage(icon, size = 20.dp)
            Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp)), maxLines = 1)
            if (trailingIcon != null) SenIconImage(trailingIcon, size = 18.dp)
        }
    }
    when (variant) {
        BtnVariant.Filled -> Button(onClick, m, enabled, shape = PillShape, contentPadding = BtnPadding, content = { content() })
        BtnVariant.Tonal -> FilledTonalButton(
            onClick, m, enabled, shape = PillShape, contentPadding = BtnPadding,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
            content = { content() },
        )
        BtnVariant.Danger -> OutlinedButton(
            onClick, m, enabled, shape = PillShape, contentPadding = BtnPadding,
            border = BorderStroke(1.dp, MaterialTheme.sen.dangerOutline),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.sen.dangerText),
            content = { content() },
        )
        BtnVariant.Text -> TextButton(onClick, m, enabled, shape = PillShape, contentPadding = PaddingValues(horizontal = 14.dp), content = { content() })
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
