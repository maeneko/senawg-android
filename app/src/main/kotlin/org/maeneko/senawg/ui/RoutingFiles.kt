package org.maeneko.senawg.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.exportBundle

/*
 * The files of «Конфигурация»: the system's picker hands back a URI, and everything after it is a byte array and the
 * name the file manager shows. Reading stops at the limit instead of loading a wrongly picked video into memory.
 */

private const val FILE_CHUNK = 16 * 1024

/** `senawg-routing-2026-11-27.json`: the name the export suggests. */
fun exportName(today: LocalDate = LocalDate.now()): String = "senawg-routing-$today.json"

/** What the picker shows for a URI, or null when the file manager does not say. */
fun displayName(ctx: Context, uri: Uri): String? = runCatching {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
    }
}.getOrNull()

/** A picked file read on the IO thread, at most [ROUTING_FILE_MAX] bytes, then read as rules. */
suspend fun readRoutingFile(ctx: Context, uri: Uri): FileResult = withContext(Dispatchers.IO) {
    val name = displayName(ctx, uri)
    val bytes = try {
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(FILE_CHUNK)
            var total = 0
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                total += read
                // The limit is checked as it is read: a file of a gigabyte is refused at its first megabyte.
                if (total > ROUTING_FILE_MAX) return@withContext FileResult.Err("Файл больше 1 МБ")
                out.write(chunk, 0, read)
            }
            out.toByteArray()
        } ?: return@withContext FileResult.Err("Не удалось прочитать файл")
    } catch (_: Exception) {
        return@withContext FileResult.Err("Не удалось прочитать файл")
    }
    parseRoutingFile(name, bytes)
}

/** The rules written into the file the person chose, as the desktop's bundle; false when the file cannot be written. */
suspend fun writeRoutingFile(ctx: Context, uri: Uri, routing: RoutingSettings): Boolean = withContext(Dispatchers.IO) {
    try {
        val text = exportBundle(routing)
        val stream = ctx.contentResolver.openOutputStream(uri) ?: return@withContext false
        stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        true
    } catch (_: Exception) {
        false
    }
}
