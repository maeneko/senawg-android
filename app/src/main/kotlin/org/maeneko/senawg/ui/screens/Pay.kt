package org.maeneko.senawg.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.format.formatDate
import org.maeneko.senawg.core.format.formatRubles
import org.maeneko.senawg.core.format.pluralDevices
import org.maeneko.senawg.core.ma7.Baseline
import org.maeneko.senawg.core.ma7.PaymentDetails
import org.maeneko.senawg.core.ma7.PaymentOutcome
import org.maeneko.senawg.core.ma7.Profile
import org.maeneko.senawg.core.ma7.paymentOutcome
import org.maeneko.senawg.ui.ProfileApi
import org.maeneko.senawg.ui.components.AmountBox
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.PaymentDetailsBlock
import org.maeneko.senawg.ui.components.PaymentResult
import org.maeneko.senawg.ui.components.PaymentSteps
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenDialog
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.theme.sen

private enum class Stage { Details, Waiting, Approved, Rejected }

/**
 * «Оплатить»: a transfer by phone number to the account MA7 names, then «Подтвердить». The money is not checked here: an admin
 * finds the transfer and confirms it, and until then the account is `processing`. After «Подтвердить» the dialog waits for that
 * answer, asking MA7 for the account every few seconds: money on the balance or a longer period means the transfer was found;
 * the account back where it was means it was not (the same rule the card uses once the dialog is closed).
 */
@Composable
internal fun PayDialog(p: Profile, api: ProfileApi, onClose: () -> Unit, onPaid: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var details by remember { mutableStateOf<PaymentDetails?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf(Stage.Details) }
    var paidUntil by remember { mutableStateOf<Long?>(null) }

    suspend fun fetchDetails() {
        error = null
        try {
            details = api.client.payment(p.login)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Не удалось получить реквизиты"
        }
    }
    LaunchedEffect(Unit) { fetchDetails() }

    LaunchedEffect(stage) {
        if (stage != Stage.Waiting) return@LaunchedEffect
        while (true) {
            delay(PAY_POLL_MS)
            val now = try { api.client.profile(p.login) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
            val outcome = paymentOutcome(Baseline(p.balance, p.paidUntil), now) ?: continue
            // A renewal puts the money on the balance and leaves the date: the date is named only when it moved.
            paidUntil = now.paidUntil?.takeIf { it > (p.paidUntil ?: 0) }
            stage = if (outcome == PaymentOutcome.APPROVED) Stage.Approved else Stage.Rejected
        }
    }

    fun confirm() {
        sending = true
        error = null
        scope.launch {
            try {
                api.client.paid(p.login)
                api.accounts.startPayment(p)
                api.log("Отправлена заявка на подтверждение оплаты MA7")
                stage = Stage.Waiting
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Не удалось отправить заявку"
            } finally {
                sending = false
            }
        }
    }

    // Once the request is sent, closing refreshes the account: it shows «Проверка оплаты» or the new date.
    val finish = if (stage == Stage.Details) onClose else onPaid
    SenDialog(
        title = "Оплата подписки",
        onClose = { if (!sending) finish() },
        actions = {
            when (stage) {
                Stage.Details -> {
                    SenButton("Отмена", onClose, variant = BtnVariant.Tonal, enabled = !sending)
                    SenButton(if (sending) "Отправляю…" else "Подтвердить", ::confirm, icon = SenIcon.Check, enabled = details != null && !sending)
                }
                Stage.Waiting -> SenButton("Закрыть", onPaid, variant = BtnVariant.Tonal)
                Stage.Approved -> SenButton("Готово", onPaid)
                Stage.Rejected -> {
                    SenButton("Закрыть", onPaid, variant = BtnVariant.Tonal)
                    SenButton("Оплатить снова", { api.accounts.dismissRejection(p.login); stage = Stage.Details }, icon = SenIcon.Card)
                }
            }
        },
    ) {
        when (stage) {
            Stage.Details -> {
                AmountBox("К оплате", formatRubles(p.monthly), "за месяц · ${pluralDevices(p.keys)}")
                details?.let { PaymentDetailsBlock(it) }
                if (details == null && error == null) Text("Загружаю реквизиты…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
                if (error != null && details == null) {
                    // The requisites did not come: «Подтвердить» stays where it is, the retry sits by the reason.
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    SenButton("Повторить", { scope.launch { fetchDetails() } }, variant = BtnVariant.Tonal)
                } else if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Text(
                    "Переведите сумму по номеру телефона через СБП, затем нажмите «Подтвердить». Администратор проверит перевод и продлит подписку.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
                )
            }
            Stage.Waiting -> {
                AmountBox("Перевод", formatRubles(p.monthly), "за месяц · ${pluralDevices(p.keys)}")
                PaymentSteps("Администратор ищет перевод — обычно это занимает до часа. Окно можно закрыть: ответ придёт в «Профиль» и уведомлением.")
            }
            Stage.Approved -> PaymentResult(approved = true, title = "Оплата подтверждена") {
                Text(paidUntil?.let { "Подписка действует до ${formatDate(it)}." } ?: "Деньги на балансе — с них продлится подписка.")
            }
            Stage.Rejected -> PaymentResult(approved = false, title = "Оплата не подтверждена") {
                Text("Администратор не нашёл перевод. Если вы оплатили, напишите админу в Telegram-бот MA7.")
                SenButton("Написать в бот", { api.accounts.dismissRejection(p.login); openBot(ctx) }, variant = BtnVariant.Text)
            }
        }
    }
}
