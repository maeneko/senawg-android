package org.maeneko.senawg.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
            Text(sum, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium), color = if (dim) MaterialTheme.sen.onSurfaceMuted else MaterialTheme.colorScheme.onSurface)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, textAlign = TextAlign.Center)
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("Отправлена" to 2, "Проверка" to 1, "Готово" to 0).forEach { (label, state) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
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

/** The admin's answer: a mark (a green tick, or a red cross), the words for it, and what it means. */
@Composable
fun PaymentResult(approved: Boolean, title: String, compact: Boolean = false, text: @Composable () -> Unit) {
    val (bg, fg) = if (approved) MaterialTheme.sen.okBg to MaterialTheme.sen.okFg else MaterialTheme.sen.errorBg to MaterialTheme.sen.errorFg
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(if (compact) 36.dp else 52.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            SenIconImage(if (approved) SenIcon.Check else SenIcon.Close, size = if (compact) 20.dp else 28.dp, tint = fg)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = if (compact) 15.sp else 17.sp))
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodySmall) { text() }
        }
    }
}

/** A card of its own inside a section (the payment on its way, its answer). */
@Composable
fun SideCard(error: Boolean = false, content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (error) MaterialTheme.sen.dangerOutline else MaterialTheme.sen.outlineVariant),
    ) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } }
}
