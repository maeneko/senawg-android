package org.maeneko.senawg.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * Material 3 Expressive motion tokens.
 *
 * material3 1.4.0 keeps `MotionScheme` internal, so the expressive physics are spelled out here with the
 * library's own numbers: spatial springs overshoot (damping 0.8), effects springs don't (damping 1), and the
 * duration/easing pairs come from the M3 token table.
 */
object SenMotion {
    // Spatial: position, size, expansion. Overshoots slightly by design.
    fun <T> defaultSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)
    fun <T> fastSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 800f)
    fun <T> slowSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 200f)

    // Effects: colour, alpha, tint. No overshoot.
    fun <T> defaultEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)
    fun <T> fastEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 3800f)
    fun <T> slowEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 800f)

    // Duration tokens, milliseconds.
    const val Short1 = 50
    const val Short2 = 100
    const val Short3 = 150
    const val Short4 = 200
    const val Medium1 = 250
    const val Medium2 = 300
    const val Medium3 = 350
    const val Medium4 = 400
    const val Long1 = 450
    const val Long2 = 500
    const val Long3 = 550
    const val Long4 = 600

    // Easing tokens.
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Fade-through: the leaving layer clears on the short, accelerating beat. */
    fun <T> fadeThroughOut(): FiniteAnimationSpec<T> = tween(Short2, easing = EmphasizedAccelerate)

    /** Fade-through: the arriving layer settles on the medium, decelerating beat. */
    fun <T> fadeThroughIn(): FiniteAnimationSpec<T> = tween(Medium1, easing = EmphasizedDecelerate)

    /**
     * A glyph's whole round. Longer than any token on purpose: a 360° turn is read at its edges, so the roll has
     * to open slowly and close gently — on the spatial spring's numbers it only blurred past as a flick.
     */
    fun <T> roll(): FiniteAnimationSpec<T> = tween(900, easing = EmphasizedDecelerate)
}
