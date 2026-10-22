package org.maeneko.senawg.ui.components

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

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
