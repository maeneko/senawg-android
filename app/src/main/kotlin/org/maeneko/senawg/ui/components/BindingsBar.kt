package org.maeneko.senawg.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.ui.theme.sen

/** How much of a key's limit is taken: a thin rounded track, filled with the accent, in the error red once every place is gone. */
@Composable
fun Meter(fraction: Float, full: Boolean, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(RoundedCornerShape(50))
                .background(if (full) MaterialTheme.sen.errorDot else MaterialTheme.colorScheme.primary),
        )
    }
}

/**
 * The slots of a master key as a bar. It is painted at [from] and moves to [to], and moves again whenever [to]
 * changes: growing by one when this phone is added, shrinking by one when it is unbound — the person sees the slot
 * being taken or given back.
 */
@Composable
fun BindingsBar(from: Int, to: Int, limit: Int, modifier: Modifier = Modifier) {
    var shown by remember { mutableIntStateOf(from) }
    LaunchedEffect(to) { shown = to }
    val fraction by animateFloatAsState(shown.toFloat() / maxOf(1, limit), tween(800, easing = StandardEasing), label = "bindings")
    Column(modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Привязки", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            Text("$shown из $limit", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        Meter(fraction, full = shown >= limit, height = 8.dp)
    }
}

/** While the server is being asked the count is not known yet: an empty bar with a short segment travelling along it. */
@Composable
fun PendingBindingsBar(label: String, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "pending")
    val x by t.animateFloat(-1f, 3.4f, infiniteRepeatable(tween(1100, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)), RepeatMode.Restart), label = "x")
    Column(modifier.fillMaxWidth().padding(horizontal = 2.dp).semantics { contentDescription = label }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Привязки", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            Text("…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(0.3f).graphicsLayer { translationX = x * size.width }
                    .clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}
