package org.maeneko.senawg.data

import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

val appJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * One JSON document in a file, written to a temp file, flushed to the disk and moved over the old one, so a crash
 * never leaves half of it — and never leaves a whole file of zeros either, which is what an unsynced rename leaves
 * behind when the phone dies in between: the size is right, the bytes are NUL, and the document is gone.
 */
class JsonFile<T>(private val file: File, private val serializer: KSerializer<T>, private val default: () -> T) {
    @Synchronized
    fun read(): T {
        if (!file.exists()) return default()
        val text = try {
            file.readText()
        } catch (_: Exception) {
            return default()
        }
        return try {
            appJson.decodeFromString(serializer, text)
        } catch (_: Exception) {
            keepBroken(text)
            default()
        }
    }

    /** The document as the file has it, or null when there is no file: a reader that must salvage a part needs this. */
    @Synchronized
    fun readRaw(): String? {
        if (!file.exists()) return null
        return try {
            file.readText()
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun write(value: T) {
        writeElement(appJson.encodeToJsonElement(serializer, value))
    }

    /** Writes a document built outside the serializer, atomically, as [write] does. */
    @Synchronized
    fun writeElement(element: JsonElement) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        val bytes = appJson.encodeToString(JsonElement.serializer(), element).toByteArray(Charsets.UTF_8)
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            // The move is atomic, but atomic only says the file is either old or new: the data has to reach the disk
            // before the move, or a phone that dies in between comes back with the new size and NUL where the JSON was.
            out.fd.sync()
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        syncDirectory()
    }

    /**
     * Keeps a document that would not read: once, beside the original, before the next write replaces it. A person
     * whose key vanished this way can then be told what happened, and a support answer is not «it is simply gone».
     */
    private fun keepBroken(text: String) {
        try {
            val bad = File(file.parentFile, file.name + ".bad")
            if (!bad.exists()) bad.writeText(text)
        } catch (_: Exception) {
            // Nothing on disk is worth the document that is still readable in memory.
        }
    }

    /** The rename itself must reach the disk as well, or the file can come back as the old one after a crash. */
    private fun syncDirectory() {
        val dir = file.parentFile ?: return
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: Exception) {
            // Not every filesystem lets a directory be opened: the data is already synced, this is the extra step.
        }
    }
}
