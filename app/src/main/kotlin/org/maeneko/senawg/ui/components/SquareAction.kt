package org.maeneko.senawg.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.maeneko.senawg.ui.theme.SenDimens
import org.maeneko.senawg.ui.theme.sen

/** What a [SquareAction] looks like: the main action, a quiet one, or the one that removes something. */
enum class SquareStyle { Primary, Tonal, Danger }

/**
 * A 48 dp tonal square with a glyph: a row's change and delete, a list's «+», the five tiles of «Продвинутый».
 * The look is the desktop's `.icon-btn` and `IconChip`; the tap target and the name are a button's.
 */
@Composable
fun SquareAction(
    icon: SenIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: SquareStyle = SquareStyle.Tonal,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val background: Color = when {
        // A greyed tile keeps its shape and its glyph's muted ink: 0.38 overall would read as a broken row.
        !enabled -> scheme.surfaceContainerHigh
        style == SquareStyle.Primary -> scheme.primary
        style == SquareStyle.Tonal -> scheme.secondaryContainer
        else -> scheme.surfaceContainerHigh
    }
    val ink: Color = when {
        !enabled -> MaterialTheme.sen.onSurfaceMuted
        style == SquareStyle.Primary -> scheme.onPrimary
        style == SquareStyle.Tonal -> scheme.onSecondaryContainer
        else -> MaterialTheme.sen.dangerText
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.size(SenDimens.tile).semantics { contentDescription = label },
        shape = RoundedCornerShape(SenDimens.tileCorner),
        color = background,
        contentColor = ink,
    ) {
        Box(contentAlignment = Alignment.Center) { SenIconImage(icon, size = SenDimens.icon) }
    }
}
