package org.maeneko.senawg.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

enum class RingState { Idle, Spinning, Up }

/** Big ring button with the state spelled out; no fill in any state: the ring and the words carry it. The arc spins while the tunnel comes up or goes down. */
@Composable
fun PowerRing(text: String, state: RingState, enabled: Boolean, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val sen = MaterialTheme.sen
    val ring by animateColorAsState(
        when (state) { RingState.Idle -> sen.outline; RingState.Spinning -> sen.outlineVariant; RingState.Up -> sen.okDot }, SenMotion.fastEffects(), label = "ring",
    )
    val ink by animateColorAsState(
        when (state) { RingState.Idle -> MaterialTheme.colorScheme.onSurface; RingState.Spinning -> sen.onSurfaceMuted; RingState.Up -> sen.okFg }, SenMotion.fastEffects(), label = "ink",
    )
    val arc = MaterialTheme.colorScheme.primary
    val angle by rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "angle",
    )
    Box(
        modifier
            .size(176.dp)
            .clip(CircleShape)
            .semantics { contentDescription = description; stateDescription = text }
            .clickable(enabled = enabled, role = Role.Switch, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(176.dp)) {
            val stroke = 4.dp.toPx()
            val inset = stroke / 2
            val box = Size(size.width - stroke, size.height - stroke)
            drawCircle(ring, radius = box.width / 2, style = Stroke(stroke))
            if (state == RingState.Spinning) {
                // The desktop's border-top + border-right: a half ring, turning once a second.
                rotate(angle + 0f) {
                    drawArc(arc, startAngle = -135f, sweepAngle = 180f, useCenter = false, topLeft = Offset(inset, inset), size = box, style = Stroke(stroke, cap = StrokeCap.Butt))
                }
            }
        }
        Text(text, color = ink, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}
