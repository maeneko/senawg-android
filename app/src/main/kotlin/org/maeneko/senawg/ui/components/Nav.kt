package org.maeneko.senawg.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInputScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import org.maeneko.senawg.ui.theme.LocalNavSkin
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.SenDimens
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

private val ItemHeight = SenDimens.itemHeight
private val CapsulePad = (SenDimens.barHeight - SenDimens.itemHeight) / 2

/** The strip's own height: the capsule plus the air it floats in — what a page leaves free at its foot. */
val NavHeight = SenDimens.barHeight + SenDimens.barVertical * 2

/**
 * How much room the pages keep clear at their foot for the navigator (and the system bar under it). The strip
 * rides over the content rather than sitting under it, so that its frost has something to soften: the lists'
 * last card slides out from beneath it, as on the desktop.
 */
val LocalNavInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/**
 * The frost itself: the content behind the strip, blurred and tinted inside the strip's own shape. The clip comes
 * first so the blur is cut to the pill and not to the rectangle the effect would otherwise leave.
 */
@Composable
private fun frostModifier(haze: HazeState?, radius: Int): Modifier {
    if (haze == null || radius <= 0) return Modifier
    // Read outside the effect's block: that block is not composable, and the theme's colour is.
    val tint = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.35f)
    return Modifier.clip(PillShape).hazeEffect(haze) {
        blurRadius = radius.dp
        backgroundColor = Color.Transparent
        tints = listOf(HazeTint(tint))
        blurredEdgeTreatment = BlurredEdgeTreatment.Unbounded
        noiseFactor = 0f
        // Half-resolution sampling: the bar is a blur anyway, and this is what keeps the drag of the slider smooth.
        inputScale = HazeInputScale.Fixed(0.5f)
    }
}

/** The desktop's glass tone: `color-mix(surface-container 86%, #000)` — a step darker so the material reads on the
 *  picture — at the frost's alpha (or solid, when the frost is off and the slab is meant to be a slab). */
private fun glassTone(base: Color, frostOn: Boolean, active: Boolean): Color {
    val tone = lerp(base.copy(alpha = 1f), Color.Black, if (active) 0.10f else 0.14f)
    return tone.copy(alpha = if (!frostOn) 1f else if (active) 0.62f else 0.48f)
}

/**
 * The desktop's modern navigator: two surfaces, not one slab — a capsule holding the stops (the picked one
 * unrolls its label on a spring, the rest are bare) and, a breath to its right, a round stop of its own.
 * On the settings screen the pair swaps jobs: the left becomes the round «Назад», the right the sections'
 * capsule — the whole strip handovers on the expressive fade-through. [haze] is the content behind it, which
 * [frostOn] lets the strip blur.
 */
@Composable
fun SenBottomBar(
    stops: List<Pair<SenIcon, String>>,
    selectedStop: Int,
    onStop: (Int) -> Unit,
    onSettings: () -> Unit,
    settingsOpen: Boolean,
    settingsTabs: List<Pair<SenIcon, String>>,
    selectedTab: Int,
    onTab: (Int) -> Unit,
    onBack: () -> Unit,
    haze: HazeState?,
    blurRadius: Int,
    frostOn: Boolean,
) {
    // The desktop's glass: the capsule tone a step darker, so the material reads, then the frost's alpha over it.
    val skin = LocalNavSkin.current
    val glass = glassTone(skin.glassBase, frostOn, active = false)
    val active = glassTone(skin.activeBase, frostOn, active = true)
    val frost = if (frostOn) frostModifier(haze, blurRadius) else Modifier
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = SenDimens.barVertical),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = settingsOpen,
            transitionSpec = {
                // The desktop's handover, times and all: the leaving face dips to rest in a breath (100ms, down to
                // 92%), and only then does the arriving one grow into place (250ms) — one navigator owns the stage
                // at a time, so the two bars never trade in the same breath. The holder's width walks between the
                // faces' measures on the spring underneath, so the pair reads as one shape changing hands.
                val out = fadeOut(tween(SenMotion.Short2, easing = SenMotion.EmphasizedAccelerate)) +
                    scaleOut(tween(SenMotion.Short2, easing = SenMotion.EmphasizedAccelerate), targetScale = 0.92f)
                val inn = fadeIn(tween(SenMotion.Medium1, delayMillis = SenMotion.Short2, easing = SenMotion.EmphasizedDecelerate)) +
                    scaleIn(
                        tween(SenMotion.Medium1, delayMillis = SenMotion.Short2, easing = SenMotion.EmphasizedDecelerate),
                        initialScale = 0.92f,
                    )
                (inn togetherWith out)
                    .using(SizeTransform(clip = false, sizeAnimationSpec = { _, _ -> SenMotion.defaultSpatial() }))
            },
            label = "navFace",
        ) { open ->
            Row(horizontalArrangement = Arrangement.spacedBy(SenDimens.barGap), verticalAlignment = Alignment.CenterVertically) {
                if (open) {
                    RoundStop(SenIcon.Back, "На главную", onBack, frost, glass)
                    // The sections ride a tighter capsule: four names do not fit the pages' air, and the picked one
                    // unrolls its label, so every dp of a neighbour's padding is one the label cannot have.
                    // The picked tab also turns as the capsule arrives, so the gear keeps rolling through the
                    // handover instead of finishing its turn before the bars even start to swap.
                    Capsule(settingsTabs, selectedTab, onTab, frost, glass, active, compact = true, turnIn = true)
                } else {
                    Capsule(stops, selectedStop, onStop, frost, glass, active)
                    RoundStop(SenIcon.Settings, "Настройки", onSettings, frost, glass, spinIn = true)
                }
            }
        }
    }
}

/** The stops' capsule: a quiet icon each, the picked one opening out with its label. */
@Composable
private fun Capsule(
    items: List<Pair<SenIcon, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    frost: Modifier,
    glass: Color,
    active: Color,
    compact: Boolean = false,
    turnIn: Boolean = false,
) {
    // A stop that was here when the bar opened is simply there; one that turns up later (the key after an
    // import, the profile after a login) grows in, as the desktop's does.
    val known = remember { mutableListOf<SenIcon>() }
    val fresh = remember { mutableListOf<SenIcon>() }
    val started = remember { booleanArrayOf(false) }
    if (!started[0]) {
        started[0] = true
        known += items.map { it.first }
    } else {
        items.forEach { if (it.first !in known) { known += it.first; fresh += it.first } }
    }
    Surface(shape = PillShape, color = glass, modifier = frost) {
        Row(
            Modifier.padding(if (compact) 6.dp else CapsulePad),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else SenDimens.itemGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { i, (icon, label) ->
                key(icon) {
                    // Only the app's own stop turns: the sections' first tab is where the app itself is
                    // described, so it is the one that answers a press with a turn; the other three stay still.
                    val item = @Composable {
                        StopItem(icon, label, i == selected, active, compact, spin = compact && i == 0, spinOnEntry = turnIn && i == 0) { onSelect(i) }
                    }
                    if (icon in fresh) {
                        // Its own transition, so the capsule does not re-animate for a stop that was always there.
                        AnimatedVisibility(
                            visibleState = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } },
                            enter = expandHorizontally(SenMotion.defaultSpatial()) +
                                fadeIn(androidx.compose.animation.core.tween(SenMotion.Short4, easing = SenMotion.EmphasizedDecelerate)) +
                                scaleIn(SenMotion.defaultSpatial(), initialScale = 0.7f),
                        ) { item() }
                    } else {
                        item()
                    }
                }
            }
        }
    }
}

/** One stop: the glyph crossfades outline→fill, the pill and label unroll on selecting — the desktop's motion. */
@Composable
private fun StopItem(
    icon: SenIcon,
    label: String,
    selected: Boolean,
    active: Color,
    compact: Boolean = false,
    spin: Boolean = false,
    spinOnEntry: Boolean = false,
    onClick: () -> Unit,
) {
    val skin = LocalNavSkin.current
    val bg by animateColorAsState(if (selected) active else Color.Transparent, SenMotion.defaultEffects(), label = "stopBg")
    val tint by animateColorAsState(if (selected) skin.strong else skin.text, SenMotion.defaultEffects(), label = "stopTint")
    // The picked stop is the only one that turns: pressing it rolls its glyph a whole round while the pill and the
    // label unroll, so the tap answers exactly where it landed. The first frame — the page opening on its own stop
    // by itself — stays still, and a neighbour's selection never turns this one.
    // The turn starts a beat late on purpose: the pill and the label open first and the gear follows, so the app's
    // own tab reads as settling into place rather than snapping at the finger. A whole round is 0 and −360 alike,
    // so the waiting frames look perfectly still.
    val turn = remember { Animatable(1f) }
    val wasPicked = remember { mutableStateOf(selected) }
    LaunchedEffect(selected, spin) {
        if (spin && selected && !wasPicked.value) {
            turn.snapTo(0f)
            delay(SenMotion.Short2.toLong())
            turn.animateTo(1f, SenMotion.roll())
        }
        wasPicked.value = selected
    }
    // Coming into the sections, the picked tab is picked from the first frame and nothing was pressed here: it
    // picks the turn up anyway, starting on the beat the arriving bar itself appears on, so the gear that turned
    // in the pages' navigator carries on turning as the sections land.
    LaunchedEffect(spinOnEntry) {
        if (spinOnEntry && selected) {
            turn.snapTo(0f)
            delay(SenMotion.Short2.toLong())
            turn.animateTo(1f, SenMotion.roll())
        }
    }
    Row(
        Modifier.height(ItemHeight).clip(PillShape).background(bg)
            .clickable(onClick = onClick).semantics { contentDescription = label }
            .padding(horizontal = if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.graphicsLayer { rotationZ = -360f * (1f - turn.value) }) {
            SenIconCrossfade(icon, selected, size = SenDimens.icon, tint = tint)
        }
        AnimatedVisibility(
            visible = selected,
            enter = expandHorizontally(SenMotion.defaultSpatial()) +
                fadeIn(androidx.compose.animation.core.tween(SenMotion.Short4, easing = SenMotion.EmphasizedDecelerate)),
            exit = shrinkHorizontally(SenMotion.fastSpatial()) +
                fadeOut(androidx.compose.animation.core.tween(SenMotion.Short3, easing = SenMotion.EmphasizedAccelerate)),
        ) {
            Row {
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, color = skin.strong, maxLines = 1, modifier = Modifier.padding(end = 4.dp))
            }
        }
    }
}

/** The stop apart: settings on the pages, «Назад» on the sections — a round a size down from the capsule. */
@Composable
private fun RoundStop(icon: SenIcon, label: String, onClick: () -> Unit, frost: Modifier, glass: Color, spinIn: Boolean = false) {
    // Opening the sections sets the gear turning: it arrives from a turn and settles — the desktop's one-shot.
    val turn = remember { Animatable(if (spinIn) 0f else 1f) }
    if (spinIn) LaunchedEffect(Unit) { turn.animateTo(1f, SenMotion.slowSpatial()) }
    // A tap gives the gear one more quarter turn before the sections take over: the turn runs into the
    // face's fade, so the button reads as the door it opens instead of a label that merely vanishes.
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(0f) }
    Surface(
        onClick = {
            if (!spinIn) {
                onClick()
            } else {
                // The handover starts on the tap itself: the gear turns on the same accelerating beat the leaving
                // bar clears on, so the roll belongs to the transition rather than to a pause before it.
                scope.launch { press.animateTo(1f, tween(SenMotion.Short2, easing = SenMotion.EmphasizedAccelerate)) }
                onClick()
            }
        },
        modifier = frost.size(56.dp).semantics { contentDescription = label },
        shape = PillShape,
        color = glass,
        contentColor = LocalNavSkin.current.text,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.graphicsLayer {
                if (spinIn) {
                    rotationZ = -120f * (1f - turn.value) - 150f * press.value
                    val s = 0.72f + 0.28f * turn.value
                    scaleX = s
                    scaleY = s
                }
            },
        ) { SenIconCrossfade(icon, selected = false, size = SenDimens.icon) }
    }
}
