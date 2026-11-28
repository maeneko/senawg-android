package org.maeneko.senawg.ui.screens

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maeneko.senawg.ui.theme.screenMargin
import org.maeneko.senawg.core.format.formatAgo
import org.maeneko.senawg.core.format.formatDate
import org.maeneko.senawg.core.format.formatRubles
import org.maeneko.senawg.core.format.pluralDays
import org.maeneko.senawg.core.ma7.CachedProfile
import org.maeneko.senawg.core.ma7.PaymentOutcome
import org.maeneko.senawg.core.ma7.Profile
import org.maeneko.senawg.core.ma7.ProfileStatus
import org.maeneko.senawg.core.ma7.PromoDiscount
import org.maeneko.senawg.core.ma7.PromoResult
import org.maeneko.senawg.core.sen.accountName
import org.maeneko.senawg.core.sen.hasAccessToken
import org.maeneko.senawg.ui.ProfileApi
import org.maeneko.senawg.ui.components.LocalNavInset
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.components.ErrorText
import org.maeneko.senawg.ui.components.FactRow
import org.maeneko.senawg.ui.components.MA7_BOT_URL
import org.maeneko.senawg.ui.components.Meter
import org.maeneko.senawg.ui.components.Mono
import org.maeneko.senawg.ui.components.PaymentResult
import org.maeneko.senawg.ui.components.RejectedText
import org.maeneko.senawg.ui.components.PaymentSteps
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenDialog
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.components.SenTextField
import org.maeneko.senawg.ui.components.SideCard
import org.maeneko.senawg.ui.components.copyToClipboard
import org.maeneko.senawg.ui.components.rememberPageScroll
import org.maeneko.senawg.ui.theme.sen

/** The paid period is a month: the bar under «Подписка» shows how much of it is left. */
private const val PERIOD_DAYS = 30

/** Days left from which the bar takes the warning tone. */
private const val LOW_DAYS = 3
private const val DAY_MS = 86_400_000L

/** How often the account, while a transfer is checked, is asked whether the admin has answered. */
const val PAY_POLL_MS = 5000L

private enum class Dlg { None, Pay, Promo, Leave, More, Fewer }

private fun statusOf(s: ProfileStatus) = when (s) {
    ProfileStatus.ACTIVE -> "Активна"
    ProfileStatus.PROCESSING -> "Проверка оплаты"
    ProfileStatus.UNPAID -> "Не оплачена"
    ProfileStatus.OVERDUE -> "Просрочена"
}

internal fun openBot(context: android.content.Context) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(MA7_BOT_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * «Профиль»: the MA7 account a master key was issued to (the login after «#» in its sen:// link): whether the subscription is
 * paid and until when, the balance, the devices, a promo code and payment. [keyless]: accounts whose key is gone from this phone
 * (revoked or unbound); they are told the way to a new one.
 */
@Composable
fun ProfileScreen(logins: List<String>, keyless: List<String>, api: ProfileApi, nowMs: Long, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().verticalScroll(rememberPageScroll()).padding(start = screenMargin(), end = screenMargin(), top = 4.dp, bottom = 4.dp + LocalNavInset.current), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        logins.forEach { login -> key(login) { ProfileSection(login, login in keyless, api, nowMs) } }
    }
}

private class Approved(val until: Long?)

/** An account younger than this is shown as it is, without asking MA7 again. */
private const val PROFILE_FRESH_MS = 5 * 60_000L

@Composable
private fun ProfileSection(login: String, keyless: Boolean, api: ProfileApi, nowMs: Long) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts = api.accounts
    // The last known account stands at once; the fresh one replaces it when MA7 answers.
    var data by remember(login) { mutableStateOf(accounts.cached(login)) }
    var error by remember(login) { mutableStateOf<String?>(null) }
    fun stale() = data.let { it == null || System.currentTimeMillis() - it.at >= PROFILE_FRESH_MS }
    var loading by remember(login) { mutableStateOf(stale()) }
    var dlg by rememberSaveable(login) { mutableStateOf(Dlg.None) }
    var discount by remember(login) { mutableStateOf<PromoDiscount?>(null) }
    // The admin turned the last payment down: a red card until «Оплатить снова» or «Написать в бот», or a few days.
    var rejected by remember(login) { mutableStateOf(accounts.paymentRejected(login)) }
    // The admin took the payment while «Профиль» was open: a green card. `until`: the new end date when it moved.
    var approved by remember(login) { mutableStateOf<Approved?>(null) }

    // Every fresh answer: shown, and read for the admin's answer to a payment request.
    fun take(entry: CachedProfile) {
        data = entry
        val before = accounts.pendingPayment(login)
        when (accounts.trackPayment(entry.profile)) {
            PaymentOutcome.APPROVED -> {
                val until = entry.profile.paidUntil
                approved = Approved(if (until != null && until > (before?.paidUntil ?: 0)) until else null)
            }
            PaymentOutcome.REJECTED -> approved = null
            // A newer request: the green card of the one before is not about it.
            null -> if (entry.profile.status == ProfileStatus.PROCESSING) approved = null
        }
        rejected = accounts.paymentRejected(login)
    }

    suspend fun load() {
        loading = true
        try {
            take(api.load(login))
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = api.failed(e)
        } finally {
            loading = false
        }
    }
    // Going back and forth between the tabs asks MA7 nothing while the account on hand is fresh; «Обновить» always asks.
    LaunchedEffect(login) { if (stale()) load() }

    // While the transfer is checked the account is asked again every few seconds, quietly: the admin's answer shows up by itself.
    val processing = data?.profile?.status == ProfileStatus.PROCESSING
    LaunchedEffect(processing, login) {
        if (!processing) return@LaunchedEffect
        while (true) {
            delay(PAY_POLL_MS)
            try { take(api.load(login)) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
    }

    val p = data?.profile
    val name = accountName(login)
    val token = hasAccessToken(login)
    // Nothing to pay for without devices, nor while a transfer is checked. A first purchase is not paid here either: the number of
    // keys is chosen in the bot, and MA7 turns «Подтвердить» down for it — after the money has gone.
    val unpaid = p?.status == ProfileStatus.UNPAID
    val canPay = p != null && p.monthly > 0 && p.status != ProfileStatus.PROCESSING && !unpaid
    val short = p != null && p.monthly > p.balance && p.status != ProfileStatus.PROCESSING && !unpaid
    // More devices only on a paid, running period: they are paid for the days left of it.
    val canAdd = p?.status == ProfileStatus.ACTIVE && !keyless
    // Fewer costs nothing and returns nothing — the places stay paid until the end date — so it is offered while the period
    // runs and while it is overdue too: an account that cannot pay right now still has to be able to cut the bill.
    val canFewer = (p?.status == ProfileStatus.ACTIVE || p?.status == ProfileStatus.OVERDUE) && !keyless

    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.sen.surfaceBright, border = BorderStroke(1.dp, MaterialTheme.sen.outlineVariant)) {
        // An answer that came in (or changed) grows the card smoothly instead of pushing everything under it in one frame.
        Column(Modifier.animateContentSize(SenMotion.defaultSpatial()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // The login is monospaced and half digits: the capsule sits level with the middle of the digits, not of the
                        // line box, which the font's tall ascent pushes up.
                        val digitsMid = with(LocalDensity.current) { 7.3.sp.roundToPx() }
                        Text(
                            name, Modifier.weight(1f, fill = false).alignBy { it[LastBaseline] - digitsMid }, fontFamily = Mono,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (p != null) StatusCapsule(p.status, Modifier.alignBy { it.measuredHeight / 2 })
                    }
                    SenIconButton(SenIcon.Copy, "Скопировать логин", { copyToClipboard(ctx, "Логин", name) }, tint = MaterialTheme.sen.onSurfaceMuted)
                    SenIconButton(SenIcon.Logout, "Выйти из аккаунта", { dlg = Dlg.Leave }, tint = MaterialTheme.sen.onSurfaceMuted)
                }
                Text(
                    "Аккаунт MA7" + (data?.let { " · обновлено ${formatAgo(it.at / 1000, nowMs)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
                )
            }

            if (p != null) {
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.sen.outlineVariant)
                Period(p, nowMs)
                FactRow("Баланс", formatRubles(p.balance))
                FactRow("К оплате", "${formatRubles(p.monthly)} в месяц")
                FactRow("Устройств") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (canFewer) SenIconButton(SenIcon.Minus, "Меньше устройств", { dlg = Dlg.Fewer }, enabled = token && p.keys > 1, tint = MaterialTheme.colorScheme.primary)
                        Text(p.keys.toString(), style = MaterialTheme.typography.bodyMedium)
                        if (canAdd) SenIconButton(SenIcon.Plus, "Больше устройств", { dlg = Dlg.More }, enabled = token, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            if (keyless) {
                Warn(
                    "На этом телефоне нет ключа этого аккаунта — его отозвали или отвязали, VPN не подключится. " +
                        (if (p != null && p.status != ProfileStatus.ACTIVE && p.status != ProfileStatus.PROCESSING) "Оплатите подписку и получите" else "Получите") +
                        " новый мастер-ключ в Telegram-боте MA7.",
                )
            }
            if (unpaid && !keyless) Warn("Подписка ещё не оплачена. Первая оплата — в Telegram-боте MA7: там выбирают, сколько нужно ключей.")
            if (short && !keyless && p != null) {
                Warn((if (p.status == ProfileStatus.OVERDUE) "Баланса не хватило на продление." else "Баланса не хватит на следующий месяц.") + " Оплатите подписку, чтобы VPN продолжал работать.")
            }
            if (processing) {
                SideCard { PaymentSteps("Обычно до часа. После подтверждения подписка продлится.") }
            }
            approved?.let { a ->
                if (!processing) SideCard {
                    Closable({ approved = null }) {
                        PaymentResult(approved = true, title = "Оплата подтверждена", compact = true) {
                            Text(if (a.until != null) "Подписка действует до ${formatDate(a.until)}." else "Деньги на балансе — с них продлится подписка.")
                        }
                    }
                }
            }
            if (rejected && !processing) {
                // The card goes with either way on from it, with the cross, or by itself after a few days.
                SideCard {
                    Closable({ accounts.dismissRejection(login); rejected = false }) {
                        PaymentResult(approved = false, title = "Оплата не подтверждена", compact = true) {
                            RejectedText { accounts.dismissRejection(login); rejected = false; openBot(ctx) }
                        }
                    }
                    if (canPay && token) SenButton("Оплатить снова", { accounts.dismissRejection(login); rejected = false; dlg = Dlg.Pay }, icon = SenIcon.Card, block = true)
                }
            }
            discount?.let { Text("Промокод применён: скидка ${formatDiscount(it)}", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.okDot) }
            error?.let { ErrorText(it, Modifier.padding(horizontal = 4.dp)) }
            if (p == null && loading) Text("Загрузка…", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)

            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.sen.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // After a rejection the red card carries «Оплатить снова»: one way to pay, not two.
                if (canPay && !rejected) SenButton("Оплатить", { approved = null; dlg = Dlg.Pay }, icon = SenIcon.Card, block = true, enabled = token)
                if (p != null) SenButton("Промокод", { discount = null; dlg = Dlg.Promo }, variant = BtnVariant.Tonal, icon = SenIcon.Ticket, block = true, enabled = token)
                SenButton(if (loading && p != null) "Обновляю…" else if (p != null) "Обновить" else "Повторить", { scope.launch { load() } }, variant = BtnVariant.Tonal, block = true, enabled = !loading)
            }
            if (p != null && !token) {
                Text(
                    "Промокоды, оплата и устройства — с новым мастер-ключом. Получите его в Telegram-боте MA7 и добавьте в приложение ещё раз: ключ и устройства останутся прежними.",
                    Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = MaterialTheme.sen.onSurfaceMuted,
                )
            }
        }
    }

    when (dlg) {
        Dlg.None -> {}
        Dlg.Leave -> LogoutDialog(login, keyless, onClose = { dlg = Dlg.None }, onLeave = { api.logout(login) })
        Dlg.Promo -> PromoDialog(login, api, onClose = { dlg = Dlg.None }, onApplied = { off ->
            dlg = Dlg.None
            discount = off
            // The discount changes what the next month costs.
            scope.launch { load() }
        })
        Dlg.Pay -> if (p != null) PayDialog(p, api, onClose = { dlg = Dlg.None }, onPaid = { dlg = Dlg.None; scope.launch { load() } })
        // Whatever happened in it — devices bought, a top-up sent — the account is asked again on the way out.
        Dlg.More, Dlg.Fewer -> if (p != null) KeysDialog(login, p.keys, startFewer = dlg == Dlg.Fewer, api = api, onClose = { dlg = Dlg.None }, onChanged = { scope.launch { load() } })
    }
}

/** The admin's answer on the account's card, a cross in its corner to put it away. */
@Composable
private fun Closable(onClose: () -> Unit, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.weight(1f)) { content() }
        // Into the card's corner: the button's own padding would push the words off the mark.
        SenIconButton(SenIcon.Close, "Закрыть", onClose, Modifier.offset(x = 10.dp, y = (-10).dp), tint = MaterialTheme.sen.onSurfaceMuted)
    }
}

@Composable
private fun StatusCapsule(status: ProfileStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        ProfileStatus.ACTIVE -> MaterialTheme.sen.okBg to MaterialTheme.sen.okFg
        ProfileStatus.PROCESSING -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ProfileStatus.UNPAID -> MaterialTheme.sen.neutralBg to MaterialTheme.sen.neutralFg
        ProfileStatus.OVERDUE -> MaterialTheme.sen.errorBg to MaterialTheme.sen.errorFg
    }
    Surface(modifier, shape = RoundedCornerShape(50), color = bg, contentColor = fg) {
        Text(statusOf(status), Modifier.padding(horizontal = 12.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}

/** A line of text that says what is wrong with the account and what to do about it. */
@Composable
internal fun Warn(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** «Подписка»: until when it is paid, and a bar of how much of the month is left. */
@Composable
private fun Period(p: Profile, nowMs: Long) {
    val days = p.paidUntil?.let { Math.ceil((it - nowMs).toDouble() / DAY_MS).toInt() }
    val summary = when {
        p.status == ProfileStatus.UNPAID || days == null -> "не оплачена"
        p.status == ProfileStatus.PROCESSING -> "платёж проверяется"
        days > 0 -> "ещё ${pluralDays(days)}"
        days == 0 -> "заканчивается сегодня"
        else -> "закончилась ${pluralDays(-days)} назад"
    }
    val left = if (days == null) 0f else (days.toFloat() / PERIOD_DAYS).coerceIn(0f, 1f)
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text("Подписка", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp))
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
        }
        Meter(left, full = days != null && days <= LOW_DAYS)
    }
    FactRow(if (days != null && days < 0) "Действовала до" else "Действует до", p.paidUntil?.let(::formatDate) ?: "—")
}

internal fun formatDiscount(d: PromoDiscount): String {
    val amount = if (d.percent) "${org.maeneko.senawg.core.format.formatAmount(d.value)} %" else "${formatRubles(d.value)} в месяц"
    return if (d.perDevice) "$amount за каждое устройство" else amount
}

/** «Промокод»: one field; applied, the dialog closes and the card says what it took off. */
@Composable
private fun PromoDialog(login: String, api: ProfileApi, onClose: () -> Unit, onApplied: (PromoDiscount) -> Unit) {
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun apply() {
        val text = code.trim()
        if (text.isEmpty() || busy) return
        busy = true
        error = null
        scope.launch {
            try {
                when (val r = api.client.promo(login, text)) {
                    is PromoResult.Applied -> { onApplied(r.discount); return@launch }
                    is PromoResult.Refused -> error = r.error
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = api.failed(e)
            }
            busy = false
        }
    }
    SenDialog(
        title = "Промокод",
        onClose = { if (!busy) onClose() },
        actions = {
            SenButton("Отмена", onClose, variant = BtnVariant.Tonal, enabled = !busy)
            SenButton(if (busy) "Применяю…" else "Применить", ::apply, icon = SenIcon.Check, enabled = !busy && code.isNotBlank())
        },
    ) {
        SenTextField(
            code, { code = it; error = null }, Modifier.fillMaxWidth(), placeholder = "Введите код", mono = true, error = error != null, readOnly = busy,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
        error?.let { ErrorText(it) }
        Text("Скидка по промокоду действует на следующие платежи за подписку.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
    }
}

/** «Выйти из аккаунта»: the login leaves the master keys; the keys, their servers and the VPN stay. */
@Composable
private fun LogoutDialog(login: String, keyless: Boolean, onClose: () -> Unit, onLeave: () -> Unit) {
    SenDialog(
        title = "Выйти из аккаунта?",
        onClose = onClose,
        actions = {
            SenButton("Отмена", onClose, variant = BtnVariant.Tonal)
            SenButton("Выйти", { onLeave(); onClose() }, variant = BtnVariant.Danger)
        },
    ) {
        Text(
            "Аккаунт ${accountName(login)} пропадёт из приложения. " + (if (keyless) "" else "Мастер-ключ и серверы останутся, VPN продолжит работать. ") +
                "Чтобы вернуть «Профиль», снова вставьте ссылку мастер-ключа с логином.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
