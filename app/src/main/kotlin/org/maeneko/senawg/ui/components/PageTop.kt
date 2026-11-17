package org.maeneko.senawg.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.sen

/** Whether the page under the header has scrolled: the page says so, [PageTop] draws the hairline. */
val LocalPageScrolled = compositionLocalOf<MutableState<Boolean>?> { null }

/** The scroll state of a page; while it is scrolled off its top, the header above it shows a hairline (the desktop's `.page-top-scrolled`). */
@Composable
fun rememberPageScroll(): ScrollState {
    val state = rememberScrollState()
    val flag = LocalPageScrolled.current
    LaunchedEffect(state, flag) { snapshotFlow { state.value > 0 }.collect { flag?.value = it } }
    DisposableEffect(flag) { onDispose { flag?.value = false } }
    return state
}

/** The header — and in «Настройки» the tabs — stay put while the page under them scrolls; a hairline says where they end. */
@Composable
fun PageTop(line: Boolean = true, content: @Composable () -> Unit) {
    val scrolled = line && LocalPageScrolled.current?.value == true
    val line by animateColorAsState(if (scrolled) MaterialTheme.sen.outlineVariant else Color.Transparent, SenMotion.fastEffects(), label = "page-top-line")
    Column(Modifier.drawBehind { drawRect(line, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 1.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx())) }) { content() }
}
