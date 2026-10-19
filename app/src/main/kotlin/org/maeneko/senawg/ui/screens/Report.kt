package org.maeneko.senawg.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.format.endpointHost
import org.maeneko.senawg.core.format.pluralEntries
import org.maeneko.senawg.core.ma7.BuiltReport
import org.maeneko.senawg.core.ma7.REPORT_MESSAGE_MAX
import org.maeneko.senawg.core.sen.accountName
import org.maeneko.senawg.ui.ProfileApi
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.Choice
import org.maeneko.senawg.ui.components.FactRow
import org.maeneko.senawg.ui.components.Mono
import org.maeneko.senawg.ui.components.Segmented
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenDialog
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenTextField
import org.maeneko.senawg.ui.components.SwitchRow
import org.maeneko.senawg.ui.theme.sen

private enum class RStep { Form, Review, Sent }

/**
 * «Репорт»: what happened, in the person's words, and the server it happened on — the one picked in the app, unless they choose
 * another — to MA7's admin panel. Each behind its own switch: the journal of the last half hour (logins and keys are already cut
 * out of it) and what the phone is. Sent from an account with the access token: [logins] are only those.
 *
 * Two steps: «Далее» puts the report together and shows it as it will go — every field, the journal itself on request — and
 * «Отправить» sends that very one; «Назад» returns to the form with everything kept.
 */
@Composable
fun ReportDialog(logins: List<String>, tunnels: List<Tunnel>, currentId: String?, recentEntries: Int, version: String, api: ProfileApi, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var login by rememberSaveable { mutableStateOf(logins.first()) }
    var text by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf(currentId?.takeIf { id -> tunnels.any { it.id == id } }.orEmpty()) }
    var withLogs by rememberSaveable { mutableStateOf(recentEntries > 0) }
    var withDevice by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var built by remember { mutableStateOf<BuiltReport?>(null) }
    var showLogs by remember { mutableStateOf(false) }
    var showDevice by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(RStep.Form) }

    fun review() {
        val message = text.trim()
        if (message.isEmpty() || busy) return
        busy = true
        error = null
        scope.launch {
            try {
                built = api.prepareReport(message, server.ifEmpty { null }, withLogs, withDevice, version)
                showLogs = false
                showDevice = false
                step = RStep.Review
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Не удалось собрать репорт"
            }
            busy = false
        }
    }

    fun send() {
        val b = built ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                api.client.report(login, b.report)
                api.log("Отправлен репорт MA7" + if (b.report.logs != null) " с журналом" else "")
                step = RStep.Sent
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Не удалось отправить репорт"
            }
            busy = false
        }
    }

    when (step) {
        RStep.Sent -> SenDialog("Репорт отправлен", onClose, actions = { SenButton("Готово", onClose) }) {
            Text("Спасибо! Репорт получен — мы посмотрим, что случилось.", style = MaterialTheme.typography.bodyMedium)
        }
        RStep.Review -> SenDialog(
            "Проверьте репорт", onClose = { if (!busy) onClose() },
            actions = {
                SenButton("Назад", { built = null; error = null; step = RStep.Form }, variant = BtnVariant.Tonal, enabled = !busy)
                SenButton(if (busy) "Отправляю…" else "Отправить", ::send, icon = SenIcon.Up, enabled = !busy)
            },
        ) {
            val b = built!!
            val r = b.report
            Text("Так репорт увидят в MA7 — ничего, кроме этого, не отправится.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FactRow("Аккаунт", accountName(login), mono = true)
                FactRow("Сервер", r.server ?: "Не связано с сервером")
                FactRow("Версия", r.appVersion, mono = true)
                FactRow("Устройство", r.systemInfo?.lineSequence()?.first()?.removePrefix("Система: ") ?: "Не прикладываются")
                FactRow("Журнал", if (r.logs != null) "${pluralEntries(b.logEntries)} за полчаса" else "Не прикладывается")
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Сообщение", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted)
                Text(r.message, style = MaterialTheme.typography.bodyMedium)
            }
            r.systemInfo?.let { info ->
                SenButton(if (showDevice) "Скрыть данные об устройстве" else "Показать данные об устройстве", { showDevice = !showDevice }, variant = BtnVariant.Text, icon = SenIcon.Info)
                if (showDevice) Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.sen.onSurfaceMuted)
            }
            r.logs?.let { logs ->
                SenButton(if (showLogs) "Скрыть журнал" else "Показать журнал", { showLogs = !showLogs }, variant = BtnVariant.Text, icon = SenIcon.Logs)
                if (showLogs) {
                    Text(
                        logs, Modifier.fillMaxWidth().heightIn(max = 240.dp).border(1.dp, MaterialTheme.sen.outlineVariant, MaterialTheme.shapes.small)
                            .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(10.dp),
                        style = MaterialTheme.typography.labelSmall, fontFamily = Mono, softWrap = false,
                    )
                }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
        RStep.Form -> SenDialog(
            "Репорт", onClose = { if (!busy) onClose() },
            actions = {
                SenButton("Отмена", onClose, variant = BtnVariant.Tonal, enabled = !busy)
                SenButton(if (busy) "Собираю…" else "Далее", ::review, enabled = !busy && text.isNotBlank())
            },
        ) {
            if (tunnels.isNotEmpty()) {
                Column {
                    Text("На каком сервере неполадки", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.sen.onSurfaceMuted, modifier = Modifier.padding(horizontal = 12.dp))
                    tunnels.forEach { t -> Choice(server == t.id, t.name, { server = t.id }, endpointHost(t.endpoint), mono = true) }
                    Choice(server.isEmpty(), "Не связано с сервером", { server = "" })
                }
            }
            SenTextField(
                text, { text = it.take(REPORT_MESSAGE_MAX); error = null }, Modifier.fillMaxWidth(), multiline = true, error = error != null, readOnly = busy,
                placeholder = "Что случилось? Например: не подключается к серверу, после обновления пропал интернет…",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            // Several MA7 accounts on this phone: the report goes from the one picked.
            if (logins.size > 1) Segmented(logins.map(::accountName), logins.indexOf(login).coerceAtLeast(0), onSelect = { login = logins[it] })
            SwitchRow(
                withLogs && recentEntries > 0, "Приложить журнал за полчаса", { withLogs = it },
                if (recentEntries == 0) "За последние полчаса в журнале ничего нет." else "Помогает найти причину. Ключи и логин в журнале уже скрыты.",
            )
            SwitchRow(
                withDevice, "Приложить данные об устройстве", { withDevice = it },
                "Система и её сборка, процессор, память, место, экран, режим экономии заряда и версия движка — без имени телефона, аккаунта и адресов. Версия SenAWG уходит всегда.",
            )
        }
    }
}
