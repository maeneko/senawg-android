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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import org.maeneko.senawg.ui.theme.sen

/** What a pasted key shows before it is saved. */
sealed interface ImportPreview {
    data class Ok(val tunnel: Tunnel) : ImportPreview
    data class Error(val message: String) : ImportPreview
}

fun previewOf(text: String, name: String?): ImportPreview? =
    if (text.isBlank()) null else try {
        ImportPreview.Ok(parseImport(text, name).tunnel)
    } catch (e: Exception) {
        ImportPreview.Error(e.message ?: "Не удалось разобрать ссылку")
    }

private const val MAX_FILE = 160 * 1024

/**
 * The key field. Once the key parses, the field gives way to a small table with the server's name and IP and a
 * «Сменить ключ» button that brings the empty field back. A vpn:// link is pasted or its .conf file picked.
 */
@Composable
fun KeyField(link: String, onLink: (String) -> Unit, fileName: String?, onFileName: (String?) -> Unit, locked: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val preview = remember(link, fileName) { previewOf(link, fileName) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readNBytes(MAX_FILE).toString(Charsets.UTF_8) } }.getOrNull()
            val name = ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
            }
            onFileName(name?.substringBeforeLast('.'))
            if (text != null) onLink(text)
        }
    }

    AnimatedContent(
        targetState = preview is ImportPreview.Ok,
        modifier = modifier.fillMaxWidth(),
        transitionSpec = { fadeIn(tween(220, easing = StandardEasing)) togetherWith fadeOut(tween(150)) },
        label = "key-face",
    ) { server ->
        if (server && preview is ImportPreview.Ok) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                KeyTable(preview.tunnel)
                SenButton("Сменить ключ", { onLink(""); onFileName(null) }, variant = BtnVariant.Tonal, block = true, enabled = !locked)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = link,
                    onValueChange = onLink,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 6,
                    readOnly = locked,
                    isError = preview is ImportPreview.Error,
                    textStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp),
                    placeholder = { Text("vpn:// или sen://…", fontFamily = Mono) },
                    shape = MaterialTheme.shapes.small,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                )
                if (preview is ImportPreview.Error) {
                    Text(preview.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SenButton("Вставить", { pasteFrom(ctx)?.let(onLink) }, variant = BtnVariant.Tonal, icon = SenIcon.Paste, enabled = !locked)
                    SenButton("Из файла", { picker.launch(arrayOf("*/*")) }, variant = BtnVariant.Tonal, icon = SenIcon.File, enabled = !locked)
                }
            }
        }
    }
}

private fun pasteFrom(ctx: Context): String? =
    ctx.getSystemService(ClipboardManager::class.java).primaryClip
        ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()?.takeIf { it.isNotEmpty() }

@Composable
private fun KeyTable(tunnel: Tunnel) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Название", color = MaterialTheme.sen.onSurfaceMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.3f))
            Text(tunnel.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("IP", color = MaterialTheme.sen.onSurfaceMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.3f))
            Text(endpointHost(tunnel.endpoint), style = MaterialTheme.typography.bodyMedium, fontFamily = Mono, modifier = Modifier.weight(0.7f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Протокол", color = MaterialTheme.sen.onSurfaceMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.3f))
            Column(Modifier.weight(0.7f)) { VersionText(tunnel) }
        }
    }
}
