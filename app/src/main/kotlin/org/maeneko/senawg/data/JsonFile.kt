package org.maeneko.senawg.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

val appJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    coerceInputValues = true
}

/** One JSON document in a file, written to a temp file and moved over the old one so a crash never leaves half of it. */
class JsonFile<T>(private val file: File, private val serializer: KSerializer<T>, private val default: () -> T) {
    @Synchronized
    fun read(): T {
        if (!file.exists()) return default()
        return try {
            appJson.decodeFromString(serializer, file.readText())
        } catch (_: Exception) {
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
        tmp.writeText(appJson.encodeToString(JsonElement.serializer(), element))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
