package org.maeneko.senawg.ui.components

import android.os.SystemClock
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The app's one SharedTransitionLayout (AppRoot): the logo is the same picture in the middle of the first run, over the greeting
 * and in the header, and flies from one place to the next the way the desktop's does from its setup into the application.
 */
val LocalLogoScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

const val LOGO_MOVE_MS = 900

/** Off at once, then a long, slow landing: most of the way is covered in the first third of the time. */
private val Glide = CubicBezierEasing(0.05f, 0.8f, 0.1f, 1f)

/** [here]: the logo is in this place now. The place that stops being it hands the logo over to the one that starts. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedLogo(here: Boolean): Modifier {
    val scope = LocalLogoScope.current ?: return this
    return with(scope) {
        sharedElementWithCallerManagedVisibility(rememberSharedContentState("logo"), here, boundsTransform = { _, _ -> tween(LOGO_MOVE_MS, easing = Glide) })
    }
}

private const val TAPS_TO_HOP = 3
private const val TAP_GAP_MS = 450L
private const val HOP_UP_MS = 170
private const val HOP_DOWN_MS = 210
private val HOP = 14.dp
private val HOP_MORE = 4.dp
private val HOP_MAX = 30.dp

/**
 * A few quick taps on the logo and it hops: up, down and a little rebound off the floor. Every tap more while they keep coming
 * makes it hop again, a bit higher each time.
 */
@Composable
fun Modifier.hopsOnTaps(): Modifier {
    val lift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // Plain holders: a tap changes them, nothing on the screen reads them.
    val taps = remember { intArrayOf(0) }
    val lastTap = remember { longArrayOf(0L) }
    return graphicsLayer { translationY = -lift.value }
        .clickable(remember { MutableInteractionSource() }, indication = null) {
            val now = SystemClock.uptimeMillis()
            taps[0] = if (now - lastTap[0] <= TAP_GAP_MS) taps[0] + 1 else 1
            lastTap[0] = now
            if (taps[0] < TAPS_TO_HOP) return@clickable
            val height = with(density) { (HOP + HOP_MORE * (taps[0] - TAPS_TO_HOP)).coerceAtMost(HOP_MAX).toPx() }
            // A new hop takes over from wherever the last one is.
            scope.launch {
                lift.animateTo(height, tween(HOP_UP_MS, easing = LinearOutSlowInEasing))
                lift.animateTo(0f, tween(HOP_DOWN_MS, easing = FastOutLinearInEasing))
                lift.animateTo(height / 4, tween(HOP_UP_MS / 2, easing = LinearOutSlowInEasing))
                lift.animateTo(0f, tween(HOP_DOWN_MS / 2, easing = FastOutLinearInEasing))
            }
        }
}
