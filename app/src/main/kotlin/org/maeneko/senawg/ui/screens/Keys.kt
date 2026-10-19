package org.maeneko.senawg.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.format.formatAgo
import org.maeneko.senawg.core.format.formatAmount
import org.maeneko.senawg.core.format.formatDate
import org.maeneko.senawg.core.format.formatRubles
import org.maeneko.senawg.core.format.pluralDays
import org.maeneko.senawg.core.format.pluralDevices
import org.maeneko.senawg.core.ma7.KeyPurchase
import org.maeneko.senawg.core.ma7.KeyQuote
import org.maeneko.senawg.core.ma7.KeyQuotes
import org.maeneko.senawg.core.ma7.PaymentDetails
import org.maeneko.senawg.core.sen.KeyDevices
import org.maeneko.senawg.ui.ProfileApi
import org.maeneko.senawg.ui.components.AmountBox
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.FactRow
import org.maeneko.senawg.ui.components.PaymentDetailsBlock
import org.maeneko.senawg.ui.components.PaymentResult
import org.maeneko.senawg.ui.components.PaymentSteps
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenDialog
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.theme.sen

private enum class KStage { Pick, Topup, Waiting, Done }

private class Note(val text: String, val good: Boolean)

private class Done(val devices: Int, val charged: Double, val fewer: Boolean)

/**
 * «Устройства»: more or fewer devices on the account, and so on its master key. MA7 prices every count from 1 to the most in one
 * answer when the dialog opens (keyquote), so «+» and «−» only turn the page.
 *
 * More: the devices above the ones already paid for this period cost their share of the month for the days left, the end date
 * stays. «Оплатить» charges exactly the sum shown — MA7 refuses another and sends the new one, shown here instead. When the
 * balance lacks, the transfer goes the way a payment does — requisites, «Подтвердить», the admin — and only the money comes
 * back: the devices are bought after it, at the sum of that moment.
 *
 * Fewer: nothing is charged or returned — the places stay paid until the end date and can be taken back free till then; from it
 * the month costs less. MA7 refuses to go below the devices bound to the key (TOO_MANY_DEVICES): the dialog lists them and the
 * person ticks the ones to unbind, this phone excepted, before the count goes down.
 */
@Composable
internal fun KeysDialog(login: String, keys: Int, startFewer: Boolean, api: ProfileApi, onClose: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var count by remember { mutableIntStateOf(maxOf(1, if (startFewer) keys - 1 else keys + 1)) }
    // One sum per count, from 1 up to the most MA7 gives.
    var table by remember { mutableStateOf<KeyQuotes?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<Note?>(null) }
    var busy by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf(KStage.Pick) }
    var result by remember { mutableStateOf<Done?>(null) }
    var details by remember { mutableStateOf<PaymentDetails?>(null) }
    var bound by remember { mutableStateOf<KeyDevices?>(null) }
    var boundError by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(listOf<Int>()) }
    var touched by remember { mutableStateOf(false) }
    // The newest request wins: an older answer that comes late is dropped.
    var asked by remember { mutableIntStateOf(0) }
    var placed by remember { mutableStateOf(false) }

    fun price() {
        val id = ++asked
        loading = true
        error = null
        scope.launch {
            try {
                val priced = api.client.keyQuotes(login)
                if (id != asked) return@launch
                table = priced
                val max = maxOf(1, priced.maxKeys)
                // The first answer says how many there really are (the card may be behind): the count starts one away from that,
                // the way the dialog was opened. Later answers leave the person's choice where it is.
                val real = priced.quotes.firstOrNull()?.current
                count = if (!placed && real != null) {
                    placed = true
                    (if (startFewer) real - 1 else real + 1).coerceIn(1, max)
                } else count.coerceIn(1, max)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == asked) error = e.message ?: "Не удалось получить расчёт"
            } finally {
                if (id == asked) loading = false
            }
        }
    }

    // On opening, and on every way back to the choice: after a top-up the balance, and with it every sum, is new.
    LaunchedEffect(stage) { if (stage == KStage.Pick) price() }

    val quotes = table?.quotes.orEmpty()
    val q: KeyQuote? = quotes.find { it.target == count }
    val current = quotes.firstOrNull()?.current ?: keys
    val max = table?.maxKeys
    val fewer = count < current
    val same = count == current
    val adding = count - current

    suspend fun loadBound() {
        boundError = null
        try {
            bound = api.accountDevices(login)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            boundError = e.message ?: "Не удалось получить устройства"
        }
    }

    // Asked once the count first goes below the current one, and again after an unbinding that failed half-way.
    LaunchedEffect(stage, fewer, bound, boundError) { if (stage == KStage.Pick && fewer && bound == null && boundError == null) loadBound() }

    val need = if (fewer && bound != null) maxOf(0, bound!!.devices.size - count) else 0
    // A count raised again needs fewer ticks: the latest ones go first.
    LaunchedEffect(need) { if (picked.size > need) picked = picked.take(need) }

    fun buy() {
        val quote = q ?: return
        if (busy) return
        busy = true
        error = null
        note = null
        scope.launch {
            try {
                when (val purchase = api.client.buyKeys(login, count, quote.amount)) {
                    is KeyPurchase.Done -> {
                        touched = true
                        api.log("MA7: устройств стало ${purchase.devices}, списано ${formatAmount(purchase.charged)} ₽")
                        result = Done(purchase.devices, purchase.charged, false)
                        stage = KStage.Done
                    }
                    // Nothing was charged: the new sum stands where the old one was, to be pressed again or not — and the rest of
                    // the table is asked again, it moved for the same reason.
                    is KeyPurchase.Refused -> {
                        table = table?.let { t -> t.copy(quotes = t.quotes.map { if (it.target == purchase.quote.target) purchase.quote else it }) }
                        note = Note(purchase.error, false)
                        price()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Не удалось оплатить"
            } finally {
                busy = false
            }
        }
    }

    // Fewer: the ticked devices go first, one by one, then the count. A failure on the way leaves the ones already unbound
    // unbound, and the list is asked again, so what is shown is what is bound.
    fun reduce() {
        if (q == null || busy) return
        busy = true
        error = null
        note = null
        scope.launch {
            try {
                for (id in picked) {
                    api.unbindAccountDevice(login, id)
                    touched = true
                }
                when (val change = api.client.buyKeys(login, count, 0.0)) {
                    is KeyPurchase.Done -> {
                        touched = true
                        result = Done(change.devices, 0.0, true)
                        stage = KStage.Done
                    }
                    is KeyPurchase.Refused -> { note = Note(change.error, false); price() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Не удалось уменьшить"
                picked = emptyList()
                bound = null
            } finally {
                busy = false
            }
        }
    }

    suspend fun fetchDetails() {
        error = null
        try {
            details = api.client.payment(login)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Не удалось получить реквизиты"
        }
    }

    fun sendTopup() {
        val quote = q ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                api.client.topup(login, count, quote.shortfall)
                api.log("Отправлена заявка на пополнение баланса MA7 под устройства")
                touched = true
                stage = KStage.Waiting
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Не удалось отправить заявку"
            } finally {
                busy = false
            }
        }
    }

    // The top-up is with the admin: the account is asked every few seconds, and once the balance holds the sum the devices are
    // priced again — the admin may take a day, and the days left with it.
    LaunchedEffect(stage) {
        val quote = q
        if (stage != KStage.Waiting || quote == null) return@LaunchedEffect
        while (true) {
            delay(PAY_POLL_MS)
            val now = try { api.client.profile(login) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
            if (now.balance < quote.amount) continue
            note = Note("Баланс пополнен: ${formatRubles(now.balance)}. Проверьте сумму и оплатите устройства", true)
            stage = KStage.Pick
        }
    }

    fun finish() {
        if (busy) return
        if (touched) onChanged()
        onClose()
    }

    SenDialog(
        title = when (stage) { KStage.Topup, KStage.Waiting -> "Пополнение баланса"; else -> "Устройства" },
        onClose = ::finish,
        actions = {
            when (stage) {
                KStage.Pick -> {
                    SenButton("Отмена", ::finish, variant = BtnVariant.Tonal, enabled = !busy)
                    val v = q
                    val enough = v != null && v.balance >= v.amount
                    val pending = loading
                    when {
                        fewer -> {
                            val ready = q != null && bound != null && picked.size >= need
                            SenButton(
                                if (busy) (if (need > 0) "Отвязываю…" else "Уменьшаю…") else if (need > 0) "Отвязать и уменьшить" else "Уменьшить", ::reduce,
                                variant = if (need > 0) BtnVariant.Danger else BtnVariant.Filled, icon = if (need > 0) SenIcon.Trash else SenIcon.Check, enabled = ready && !busy && !pending,
                            )
                        }
                        same -> SenButton("Без изменений", {}, icon = SenIcon.Check, enabled = false)
                        v != null && !enough -> SenButton("Пополнить на ${formatAmount(v.shortfall)} ₽", { stage = KStage.Topup; note = null; if (details == null) scope.launch { fetchDetails() } }, icon = SenIcon.Card, enabled = !busy && !pending)
                        else -> SenButton(
                            if (busy) "Оплачиваю…" else if (v != null && v.amount > 0) "Оплатить ${formatAmount(v.amount)} ₽" else "Добавить", ::buy,
                            icon = SenIcon.Check, enabled = q != null && !busy && !pending,
                        )
                    }
                }
                KStage.Topup -> {
                    SenButton("Назад", { stage = KStage.Pick }, variant = BtnVariant.Tonal, enabled = !busy)
                    SenButton(if (busy) "Отправляю…" else "Подтвердить", ::sendTopup, icon = SenIcon.Check, enabled = details != null && !busy)
                }
                KStage.Waiting -> SenButton("Закрыть", ::finish, variant = BtnVariant.Tonal)
                KStage.Done -> SenButton("Готово", ::finish)
            }
        },
    ) {
        when (stage) {
            KStage.Pick -> PickBody(
                count, { count = it }, max, current, q, quotes, loading, busy, fewer, same, adding, bound, boundError, picked, need, note, error,
                onPick = { id, on -> picked = if (on) picked + id else picked - id },
                onRetryBound = { boundError = null },
            )
            KStage.Topup, KStage.Waiting -> {
                AmountBox("К пополнению", q?.let { formatRubles(it.shortfall) } ?: "—", "под ${pluralDevices(count)}")
                details?.let { PaymentDetailsBlock(it) }
                if (details == null && error == null) Text("Загружаю реквизиты…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (error != null && details == null) SenButton("Повторить", { scope.launch { fetchDetails() } }, variant = BtnVariant.Tonal)
                if (stage == KStage.Topup) {
                    Text(
                        "Переведите сумму по номеру телефона через СБП и нажмите «Подтвердить». Администратор проверит перевод и зачислит деньги на баланс — с него и оплатятся устройства.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted,
                    )
                } else {
                    PaymentSteps("Администратор ищет перевод. Когда подтвердит, деньги придут на баланс и здесь появится расчёт — окно можно закрыть и вернуться в «Устройства» позже.")
                }
            }
            KStage.Done -> {
                val until = q?.paidUntil?.let(::formatDate)
                val r = result
                PaymentResult(approved = true, title = if (r?.fewer == true) "Устройств стало меньше" else "Устройства добавлены") {
                    Text(
                        "Теперь ${pluralDevices(r?.devices ?: count)}" + (if (r != null && r.charged > 0) ", с баланса списано ${formatRubles(r.charged)}" else "") + ". " +
                            (if (r?.fewer == true) "${if (until != null) "С $until" else "Со следующего месяца"} подписка будет стоить ${q?.let { formatRubles(it.monthlyNext) } ?: "—"} в месяц." + (if (until != null) " До $until места можно вернуть бесплатно." else "")
                            else "Мастер-ключ уже принимает новые устройства — добавьте его ссылку в SenAWG на каждом. ${if (until != null) "С $until" else "Со следующего месяца"} подписка будет стоить ${q?.let { formatRubles(it.monthlyNext) } ?: "—"} в месяц."),
                    )
                }
            }
        }
    }
}

@Composable
private fun PickBody(
    count: Int, setCount: (Int) -> Unit, max: Int?, current: Int, v: KeyQuote?, quotes: List<KeyQuote>, pending: Boolean, busy: Boolean,
    fewer: Boolean, same: Boolean, adding: Int, bound: KeyDevices?, boundError: String?, picked: List<Int>, need: Int, note: Note?, error: String?,
    onPick: (Int, Boolean) -> Unit, onRetryBound: () -> Unit,
) {
    val enough = v != null && v.balance >= v.amount
    val free = if (v != null && !fewer) adding - v.addKeys else 0
    val until = v?.paidUntil?.let(::formatDate)
    val now = quotes.find { it.target == current }

    // The count: «Устройств будет», minus, the number, plus.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Устройств будет", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sen.onSurfaceMuted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SenIconButton(SenIcon.Minus, "Меньше", { setCount(count - 1) }, enabled = !busy && count > 1, tint = MaterialTheme.colorScheme.primary)
            Text(count.toString(), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium))
            SenIconButton(SenIcon.Plus, "Больше", { setCount(count + 1) }, enabled = !busy && (max == null || count < max), tint = MaterialTheme.colorScheme.primary)
        }
    }

    if (fewer) {
        AmountBox(
            if (until != null) "С $until в месяц" else "В месяц", v?.let { formatRubles(it.monthlyNext) } ?: "—",
            if (now != null) "вместо ${formatRubles(now.monthlyNext)} · сейчас ничего не списывается" else "сейчас ничего не списывается", dim = pending,
        )
    } else {
        AmountBox(
            if (same) "Устройств столько же" else "Доплата сейчас", v?.let { formatRubles(if (same) it.monthlyNext else it.amount) } ?: "—",
            when {
                v == null -> if (pending) "Считаю…" else "нет расчёта"
                same -> "в месяц, как сейчас"
                v.amount > 0 -> "за ${pluralDays(v.daysLeft)} из ${v.periodDays} до конца подписки"
                else -> "уже оплачено в этом периоде"
            },
            dim = pending,
        )
    }

    if (v != null && !fewer && !same) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (v.addKeys > 0) {
                FactRow("Расчёт", "${v.addKeys} × ${formatRubles(v.price)}" + (if (v.discountMonthly > 0) " − ${formatRubles(v.discountMonthly)}" else "") + " × ${v.daysLeft}/${v.periodDays}")
            }
            if (free > 0) FactRow("Без доплаты", pluralDevices(free))
            FactRow(if (until != null) "С $until" else "В месяц", "${formatRubles(v.monthlyNext)} в месяц")
            FactRow("Баланс", formatRubles(v.balance))
        }
    }

    if (fewer) {
        if (bound == null && boundError == null) Text("Проверяю привязанные устройства…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
        if (boundError != null) {
            Text(boundError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            SenButton("Повторить", onRetryBound, variant = BtnVariant.Tonal)
        }
        if (bound != null && need > 0) {
            Text(
                "Привязано ${pluralDevices(bound.devices.size)} — отметьте ${if (need == 1) "одно, которое" else "$need, которые"} отвязать:",
                style = MaterialTheme.typography.bodyMedium,
            )
            val sec = System.currentTimeMillis()
            bound.devices.forEach { d ->
                val on = d.id in picked
                val locked = d.current || (!on && picked.size >= need)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, enabled = !busy && !locked, role = Role.Checkbox) { onPick(d.id, it) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(on, null, enabled = !busy && !locked)
                    Column {
                        Text(d.name.ifEmpty { "Без имени" }, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            when {
                                d.current -> "это устройство — отвязывается во вкладке «Ключ»"
                                d.lastSeen != null && d.lastSeen > 0 -> "активность ${formatAgo(d.lastSeen, sec)}"
                                else -> "ещё не выходило на связь"
                            },
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted,
                        )
                    }
                }
            }
        }
    }

    note?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, color = if (it.good) MaterialTheme.sen.okDot else MaterialTheme.colorScheme.error) }
    if (v != null && !fewer && !same && !enough) {
        Text(
            "На балансе не хватает ${formatRubles(v.shortfall)}. Пополните его — после подтверждения устройства можно будет оплатить здесь же.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (v != null && fewer) {
        Text(
            "Деньги за текущий период не возвращаются${if (until != null) ": до $until места можно вернуть бесплатно" else ""}." + if (need > 0) " Отвязанные устройства отключатся от VPN." else "",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = MaterialTheme.sen.onSurfaceMuted,
        )
    }
    if (v != null && !fewer && !same) {
        Text(
            (if (free > 0 && v.addKeys == 0) "Эти места уже оплачены до конца подписки — добавляются бесплатно. " else "Дата окончания подписки не меняется. ") +
                "Мастер-ключ сразу примет ${pluralDevices(count)}: добавьте его ссылку на новом устройстве.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = MaterialTheme.sen.onSurfaceMuted,
        )
    }
}
