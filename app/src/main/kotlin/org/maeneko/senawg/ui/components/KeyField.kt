package org.maeneko.senawg.ui.components

import android.content.ClipboardManager
import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.parseImport
import org.maeneko.senawg.core.format.endpointHost
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.core.sen.MasterKeyPreview
import org.maeneko.senawg.core.sen.addrString
import org.maeneko.senawg.core.sen.decodeSenLink
import org.maeneko.senawg.core.sen.isSenLink
import org.maeneko.senawg.ui.theme.sen

/** What a pasted key shows before it is saved. */
sealed interface ImportPreview {
    data class Ok(val tunnel: Tunnel) : ImportPreview

    /** A sen:// link is only read, not registered (registering takes one of the key's device slots): its name and where it asks. */
    data class Master(val key: MasterKeyPreview) : ImportPreview
    data class Error(val message: String) : ImportPreview

    val valid: Boolean get() = this is Ok || this is Master
}

fun previewOf(text: String, name: String?): ImportPreview? =
    if (text.isBlank()) null else try {
        if (isSenLink(text)) {
            val l = decodeSenLink(text)
            ImportPreview.Master(MasterKeyPreview(l.name, addrString(l.addrs[0]), l.tls))
        } else {
            ImportPreview.Ok(parseImport(text, name).tunnel)
        }
    } catch (e: Exception) {
        ImportPreview.Error(e.message ?: "Не удалось разобрать ссылку")
    }

/** What the key's server said about its slots while a pasted master key waits to be added. */
private sealed interface Peek {
    data object Asking : Peek
    data object Unknown : Peek
    data class Known(val bindings: KeyBindings) : Peek
}

/** How long the bar of a master key's slots stays on screen after the key is added. */
const val BAR_MS = 1500L

private const val MAX_FILE = 160 * 1024

/** At most [max] bytes of the stream: InputStream.readNBytes is API 33. */
private fun java.io.InputStream.readUpTo(max: Int): ByteArray {
    val buf = ByteArray(max)
    var n = 0
    while (n < max) {
        val got = read(buf, n, max - n)
        if (got < 0) break
        n += got
    }
    return buf.copyOf(n)
}

/**
 * The key field. Once the key parses, the field gives way to a small table with the server's name and IP and a
 * «Сменить ключ» button that brings the empty field back. A vpn:// link is pasted or its .conf file picked.
 */
@Composable
fun KeyField(
    link: String,
    onLink: (String) -> Unit,
    fileName: String?,
    onFileName: (String?) -> Unit,
    locked: Boolean,
    modifier: Modifier = Modifier,
    /** Asks a pasted master key's server how many slots are taken; null is «cannot say». */
    peek: (suspend (String) -> KeyBindings?)? = null,
    /** A master key was just registered: the slot it took, shown as a bar that grows by one. */
    registered: KeyBindings? = null,
) {
    val ctx = LocalContext.current
    val preview = remember(link, fileName) { previewOf(link, fileName) }
    // Asked as the link is pasted, before anything is registered; the bar then stands at the number it found.
    var asked by remember { mutableStateOf<Peek>(Peek.Asking) }
    var waited by remember { mutableStateOf(false) }
    val master = preview as? ImportPreview.Master
    LaunchedEffect(link, master != null) {
        if (master == null || peek == null) return@LaunchedEffect
        asked = Peek.Asking
        waited = true
        asked = peek(link)?.let { Peek.Known(it) } ?: Peek.Unknown
    }
    var scanning by remember { mutableStateOf(false) }
    if (scanning) QrScannerDialog(onResult = { onFileName(null); onLink(it); scanning = false }, onClose = { scanning = false })
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readUpTo(MAX_FILE).toString(Charsets.UTF_8) } }.getOrNull()
            val name = ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
            }
            onFileName(name?.substringBeforeLast('.'))
            if (text != null) onLink(text)
        }
    }

    AnimatedContent(
        targetState = preview?.valid == true,
        modifier = modifier.fillMaxWidth(),
        transitionSpec = { fadeIn(tween(220, easing = StandardEasing)) togetherWith fadeOut(tween(150)) },
        label = "key-face",
    ) { server ->
        if (server && preview != null && preview.valid) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (preview) {
                    is ImportPreview.Ok -> KeyTable(listOf("Название" to preview.tunnel.name, "IP" to endpointHost(preview.tunnel.endpoint)))
                    is ImportPreview.Master -> {
                        KeyTable(listOf("Мастер-ключ" to preview.key.name.ifEmpty { "Без названия" }, "Сервер" to preview.key.address))
                        val known = (asked as? Peek.Known)?.bindings
                        when {
                            // Registered: the bar grows by the slot just taken.
                            registered != null -> BindingsBar(from = known?.used ?: maxOf(0, registered.used - 1), to = registered.used, limit = registered.limit)
                            known != null -> BindingsBar(from = if (waited) 0 else known.used, to = known.used, limit = known.limit)
                            peek != null && (locked || asked == Peek.Asking) -> PendingBindingsBar(if (locked) "Регистрирую устройство" else "Спрашиваю сервер")
                        }
                    }
                    is ImportPreview.Error -> Unit
                }
                SenButton("Сменить ключ", { onLink(""); onFileName(null) }, variant = BtnVariant.Tonal, block = true, enabled = !locked)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SenTextField(
                    value = link,
                    onValueChange = onLink,
                    placeholder = "vpn:// или sen://…",
                    mono = true,
                    multiline = true,
                    readOnly = locked,
                    error = preview is ImportPreview.Error,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                    trailing = {
                        if (!locked) SenIconButton(
                            SenIcon.Paste, "Вставить", { pasteFrom(ctx)?.let(onLink) },
                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                        )
                    },
                )
                if (preview is ImportPreview.Error) {
                    Text(preview.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SenButton("QR-код", { scanning = true }, Modifier.weight(1f), variant = BtnVariant.Tonal, icon = SenIcon.Qr, enabled = !locked)
                    SenButton("Из файла", { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f), variant = BtnVariant.Tonal, icon = SenIcon.File, enabled = !locked)
                }
            }
        }
    }
}

private fun pasteFrom(ctx: Context): String? =
    ctx.getSystemService(ClipboardManager::class.java).primaryClip
        ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()?.takeIf { it.isNotEmpty() }

/** The desktop's key–value table: a label column, a value column, hairlines between the rows. */
@Composable
private fun KeyTable(rows: List<Pair<String, String>>) {
    androidx.compose.material3.Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.sen.surfaceBright,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.sen.outline),
    ) {
        Column {
            rows.forEachIndexed { i, (label, value) ->
                if (i > 0) androidx.compose.material3.HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.sen.outline)
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = MaterialTheme.sen.onSurfaceMuted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(112.dp))
                    Box(Modifier.weight(1f)) {
                        if (i == 0) Text(value, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        else Text(value, style = MaterialTheme.typography.labelLarge, fontFamily = Mono)
                    }
                }
            }
        }
    }
}
