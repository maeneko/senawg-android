package org.maeneko.senawg.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import org.maeneko.senawg.ui.theme.SenMotion
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.ui.components.hopsOnTaps
import org.maeneko.senawg.ui.components.sharedLogo
import org.maeneko.senawg.ui.theme.PillShape
import kotlinx.coroutines.delay
import org.maeneko.senawg.ImportResult
import org.maeneko.senawg.core.ma7.AppNotice
import org.maeneko.senawg.ui.components.NoticeList
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.ui.components.BAR_MS
import org.maeneko.senawg.R
import org.maeneko.senawg.ui.components.ImportPreview
import org.maeneko.senawg.ui.components.KeyField
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconImage
import org.maeneko.senawg.ui.components.previewOf
import org.maeneko.senawg.ui.theme.sen

private const val TOAST_MS = 1600L
private val LEAVE_MS = SenMotion.Medium2.toLong()
private const val ENTER_MS = SenMotion.Medium4
private val STAGGER_MS = SenMotion.Short2.toLong()
private const val INTRO_OUT_MS = SenMotion.Short4
private val GREET_IN_DELAY_MS = SenMotion.Short3.toLong()
private const val RISE_MS = SenMotion.Long2
private val RISE_STAGGER_MS = SenMotion.Short1.toLong()
private val INTRO_LOGO = 96.dp
private val GREET_LOGO = 52.dp

/** The logo's corners, as a share of its side: the same shape at either size. */
private const val LOGO_RADIUS = 14f / 52f

private enum class Phase { Input, Saving, Done, Leaving }

/**
 * First run: the logo alone in the middle and «Добро пожаловать» (as the desktop's setup opens), once; the logo then moves to
 * its place over the greeting, whose one field takes the first key, and from there, once the key is in, to the header.
 */
@Composable
fun WelcomeScreen(
    intro: Boolean,
    /** The logo is on this screen; false while the application takes over and the logo flies to the header. */
    here: Boolean,
    /** What the header shows: «0.9.2». */
    version: String,
    onWelcomed: () -> Unit,
    onImport: suspend (String, String?) -> ImportResult,
    onPeek: suspend (String) -> KeyBindings?,
    notices: List<AppNotice>,
    onDismissNotice: (String) -> Unit,
    hold: (Boolean) -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(
            intro,
            // The intro lets go as the logo shoots off; the greeting's parts rise in one by one (rise) while it slows down to its place.
            transitionSpec = { EnterTransition.None togetherWith fadeOut(tween(INTRO_OUT_MS, easing = SenMotion.EmphasizedAccelerate)) using null },
            label = "welcome",
        ) { showIntro ->
            // The same pixels everywhere: the logo flies from the middle to the greeting's corner rather than fading over.
            if (showIntro) Intro(Modifier.sharedLogo(here && intro), version, onWelcomed)
            else Greeting(Modifier.sharedLogo(here && !intro), onImport, onPeek, notices, onDismissNotice, hold)
        }
    }
}

/** The logo grows in, its name and the button follow it up: nothing else on the screen. */
@Composable
private fun Intro(logo: Modifier, version: String, onWelcomed: () -> Unit) {
    val shown = remember { Animatable(0f) }
    val caption = remember { Animatable(0f) }
    val button = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // One after another, a beat apart: the logo, its name, the button.
        for (part in listOf(shown, caption, button)) {
            launch { part.animateTo(1f, tween(ENTER_MS, easing = SenMotion.EmphasizedDecelerate)) }
            delay(STAGGER_MS)
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painterResource(R.drawable.logo), null,
                logo.size(INTRO_LOGO).graphicsLayer {
                    alpha = shown.value
                    val s = 0.92f + 0.08f * shown.value
                    scaleX = s; scaleY = s
                    translationY = (1 - shown.value) * 14.dp.toPx()
                }.hopsOnTaps().clip(RoundedCornerShape(INTRO_LOGO * LOGO_RADIUS)),
            )
            // The name stays behind when the logo flies off: the greeting has its own words.
            Column(
                Modifier.padding(top = 20.dp).graphicsLayer { alpha = caption.value; translationY = (1 - caption.value) * 14.dp.toPx() },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("SenAWG", style = MaterialTheme.typography.headlineMedium)
                Text("v$version-android", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sen.onSurfaceMuted)
            }
        }
        SenButton(
            "Добро пожаловать", onWelcomed,
            Modifier.graphicsLayer { alpha = button.value; translationY = (1 - button.value) * 14.dp.toPx() },
            block = true,
        )
    }
}

/** One field for the first key; «Далее» appears once the key parses. */
@Composable
private fun Greeting(
    logo: Modifier,
    onImport: suspend (String, String?) -> ImportResult,
    onPeek: suspend (String) -> KeyBindings?,
    notices: List<AppNotice>,
    onDismissNotice: (String) -> Unit,
    hold: (Boolean) -> Unit,
) {
    var link by rememberSaveable { mutableStateOf("") }
    var fileName by rememberSaveable { mutableStateOf<String?>(null) }
    var phase by remember { mutableStateOf(Phase.Input) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var registered by remember { mutableStateOf<KeyBindings?>(null) }
    val scope = rememberCoroutineScope()
    val valid = remember(link, fileName) { previewOf(link, fileName)?.valid == true }

    LaunchedEffect(phase) {
        when (phase) {
            Phase.Done -> { delay(TOAST_MS); phase = Phase.Leaving }
            Phase.Leaving -> { delay(LEAVE_MS); hold(false) }
            else -> Unit
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            // The greeting and the key field in the middle, «Далее» at the very bottom, in thumb reach.
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                // A key revoked while it was the only one leaves the list empty: this is where the person lands, and should hear why.
                if (notices.isNotEmpty()) Box(Modifier.rise(0)) { NoticeList(notices, onDismissNotice, onAction = null) }
                Box(Modifier.padding(bottom = 12.dp)) { Image(painterResource(R.drawable.logo), null, logo.size(GREET_LOGO).hopsOnTaps().clip(RoundedCornerShape(GREET_LOGO * LOGO_RADIUS))) }
                Text("Приветствую вас!", Modifier.rise(1), style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (valid) "Ваш первый сервер:" else "Вставьте ваш первый ключ:",
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.rise(2).padding(top = 4.dp),
                )
                Box(Modifier.rise(3)) { KeyField(link, { link = it; saveError = null }, fileName, { fileName = it }, locked = phase != Phase.Input, peek = onPeek, registered = registered) }
                saveError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.BottomCenter) {
                if (valid) {
                    SenButton(
                        if (phase == Phase.Saving) "Добавляю…" else "Далее",
                        onClick = {
                            phase = Phase.Saving
                            hold(true) // the screen must outlive the moment the list stops being empty, or the note is never seen
                            scope.launch {
                                when (val r = onImport(link, fileName)) {
                                    is ImportResult.Ok -> {
                                        // A master key took a slot: let the bar be seen growing before the note.
                                        if (r.bindings != null) { registered = r.bindings; delay(BAR_MS) }
                                        phase = Phase.Done
                                    }
                                    is ImportResult.Failed -> { saveError = r.error; phase = Phase.Input; hold(false) }
                                }
                            }
                        },
                        block = true,
                        enabled = phase == Phase.Input,
                    )
                }
                // The green note floats over the button's place, as the desktop's does: the button is 48dp tall now, so
                // the note keeps the same air above it.
                Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp)) { AnimatedVisibility(phase == Phase.Done || phase == Phase.Leaving, enter = fadeIn(SenMotion.fastEffects()), exit = fadeOut(SenMotion.fastEffects())) {
                    Surface(shape = PillShape, color = MaterialTheme.sen.okBg, contentColor = MaterialTheme.sen.okFg, shadowElevation = 4.dp) {
                        Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            SenIconImage(SenIcon.Check, size = 18.dp, tint = MaterialTheme.sen.okFg)
                            Text("Приятного пользования! :З", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.sen.okFg)
                        }
                    }
                } }
            }
        }
    }
}

/**
 * Fades in and rises 14 dp, [order] beats after the greeting opens — the desktop's setup-in: its parts come one by one rather
 * than all at once.
 */
@Composable
private fun Modifier.rise(order: Int): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(GREET_IN_DELAY_MS + order * RISE_STAGGER_MS)
        shown.animateTo(1f, tween(RISE_MS, easing = SenMotion.EmphasizedDecelerate))
    }
    return graphicsLayer { alpha = shown.value; translationY = (1 - shown.value) * 14.dp.toPx() }
}
