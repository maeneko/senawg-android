package org.maeneko.senawg.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.core.ma7.PaymentDetails
import org.maeneko.senawg.ui.theme.sen

/** The bot a person writes to when a payment was turned down (the site links the same one). */
const val MA7_BOT_URL = "https://t.me/ma7amnesiabot"

/** «К оплате · 300 ₽ · за месяц»: the sum in a card of its own, as the dialogs of payment show it. */
@Composable
fun AmountBox(label: String, sum: String, sub: String, modifier: Modifier = Modifier, dim: Boolean = false) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
            RollingSum(sum, MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), if (dim) MaterialTheme.sen.onSurfaceMuted else MaterialTheme.colorScheme.onSurface)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, textAlign = TextAlign.Center)
        }
    }
}

private const val ROLL_MS = 300
private val Roll = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * The sum as an odometer: on a change only the signs that differ turn, each in its own window — up when the sum grows, down when
 * it shrinks. The signs are matched from the right, so the units stay over the units when «980 ₽» becomes «1 020 ₽».
 */
@Composable
private fun RollingSum(sum: String, style: TextStyle, color: Color) {
    val value = sum.filter { it.isDigit() || it == ',' }.replace(',', '.').toDoubleOrNull()
    var last by remember { mutableStateOf(value) }
    val up = remember(sum) { value == null || last.let { it == null || value >= it } }
    SideEffect { last = value }
    Row {
        sum.forEachIndexed { i, ch ->
            key(sum.length - i) {
                AnimatedContent(
                    ch, Modifier.clipToBounds(),
                    transitionSpec = {
                        val dir = if (up) 1 else -1
                        (fadeIn(tween(ROLL_MS, easing = Roll)) + slideInVertically(tween(ROLL_MS, easing = Roll)) { it * dir }) togetherWith
                            (fadeOut(tween(ROLL_MS / 2)) + slideOutVertically(tween(ROLL_MS, easing = Roll)) { -it * dir }) using
                            SizeTransform(clip = false)
                    },
                    contentAlignment = Alignment.Center,
                    label = "sum",
                ) { Text(it.toString(), style = style, color = color) }
            }
        }
    }
}

/** A line of a fact sheet: the name on the left, the value on the right. */
@Composable
fun FactRow(label: String, modifier: Modifier = Modifier, value: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sen.onSurfaceMuted)
        Spacer(Modifier.weight(1f).widthIn(min = 12.dp))
        value()
    }
}

@Composable
fun FactRow(label: String, value: String, modifier: Modifier = Modifier, mono: Boolean = false) =
    FactRow(label, modifier) { Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = if (mono) Mono else null) }

/** Puts [text] on the clipboard; the system says so itself on new Androids. */
fun copyToClipboard(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
}

/** The requisites MA7 gives: bank, phone (copyable), recipient. */
@Composable
fun PaymentDetailsBlock(details: PaymentDetails) {
    val ctx = LocalContext.current
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FactRow("Банк", details.bank)
            FactRow("Номер телефона") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(details.phone, style = MaterialTheme.typography.bodyMedium, fontFamily = Mono)
                    SenIconButton(SenIcon.Copy, "Скопировать номер", { copyToClipboard(ctx, "Номер", details.phone.filter { it.isDigit() || it == '+' }) }, tint = MaterialTheme.colorScheme.primary)
                }
            }
            details.recipient?.let { FactRow("Получатель", it) }
        }
    }
}

/**
 * A payment request on its way: «Отправлена → Проверка → Готово», the first done, the second turning while the admin looks for
 * the transfer, the last still to come — and under them, in words, what is going on.
 */
@Composable
fun PaymentSteps(text: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Equal thirds, not SpaceEvenly: the labels differ in width, and the middle step would drift off the centre.
        Row(Modifier.fillMaxWidth()) {
            listOf("Отправлена" to 2, "Проверка" to 1, "Готово" to 0).forEach { (label, state) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(if (state == 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (state) {
                            2 -> SenIconImage(SenIcon.Check, size = 16.dp, tint = MaterialTheme.colorScheme.onPrimary)
                            1 -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(label, style = MaterialTheme.typography.labelSmall, color = if (state == 0) MaterialTheme.sen.onSurfaceMuted else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
    }
}

/**
 * The admin's answer, as the desktop's: a large round mark — a green tick, or a red cross — the words for it under it, and what it
 * means. [compact]: the same on the account's card, the mark beside the words, smaller.
 */
@Composable
fun PaymentResult(approved: Boolean, title: String, compact: Boolean = false, text: @Composable () -> Unit) {
    val (bg, fg) = if (approved) MaterialTheme.sen.okBg to MaterialTheme.sen.okFg else MaterialTheme.sen.errorBg to MaterialTheme.sen.errorFg
    val grow = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(320, easing = EmphasizedDecelerate)) }
    val mark = @Composable {
        Box(
            Modifier.size(if (compact) 40.dp else 64.dp).graphicsLayer { scaleX = grow.value; scaleY = grow.value; alpha = (grow.value - 0.6f) / 0.4f }.clip(CircleShape).background(bg),
            contentAlignment = Alignment.Center,
        ) { SenIconImage(if (approved) SenIcon.Check else SenIcon.Close, size = if (compact) 22.dp else 32.dp, tint = fg) }
    }
    val words = @Composable { modifier: Modifier, align: TextAlign ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp), horizontalAlignment = if (compact) Alignment.Start else Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = if (compact) 15.sp else 18.sp, fontWeight = FontWeight.Medium), textAlign = align)
            CompositionLocalProvider(
                LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(fontSize = if (compact) 13.sp else 14.sp, color = MaterialTheme.sen.onSurfaceMuted, textAlign = align),
            ) { text() }
        }
    }
    if (compact) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
            mark()
            words(Modifier.weight(1f), TextAlign.Start)
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            mark()
            words(Modifier.fillMaxWidth(), TextAlign.Center)
        }
    }
}

/** What a turned-down payment says, the bot a link in the words — as on the desktop, where three buttons do not fit. */
@Composable
fun RejectedText(onBot: () -> Unit) {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium))
    Text(
        buildAnnotatedString {
            append("Администратор не нашёл перевод. Если вы оплатили, напишите ")
            withLink(LinkAnnotation.Clickable("bot", link) { onBot() }) { append("админу") }
            append(".")
        },
    )
}

/** A card of its own inside a section (the payment on its way, its answer): the desktop's `.pay-card`. */
@Composable
fun SideCard(content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.sen.outlineVariant),
    ) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } }
}
