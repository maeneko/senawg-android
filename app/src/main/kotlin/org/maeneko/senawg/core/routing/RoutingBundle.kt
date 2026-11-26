package org.maeneko.senawg.core.routing

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.maeneko.senawg.data.appJson

/*
 * The file «Экспорт» writes and «Импорт» reads, shared with the desktop: src/shared/configBundle.ts there, and
 * src/main/config/bundle.ts for what a picked file may hold. A bundle is `format`, `version`, `exportedAt` and the
 * routing rules; a bare routing object is taken as rules too, so a hand-saved «Продвинутый» text imports as it is.
 *
 * The rules themselves are read by [sanitizeRouting], the same all-or-nothing check «Применить» goes through: a file
 * either yields rules this application can apply, or a sentence saying why it does not.
 */

const val ROUTING_BUNDLE_FORMAT = "senawg-routing"
const val ROUTING_BUNDLE_VERSION = 1
const val ROUTING_BUNDLE_MAX_BYTES = 1024 * 1024

sealed interface BundleRead {
    data class Ok(val routing: RoutingSettings) : BundleRead

    /** Человеку: что не так, и где — если место в тексте известно. */
    data class Err(val message: String, val line: Int? = null, val column: Int? = null) : BundleRead
}

/** [appJson]'s reading rules with the desktop's two-space layout: `JSON.stringify(bundle, null, 2)` there. */
@OptIn(ExperimentalSerializationApi::class)
private val bundleJson = Json(appJson) { prettyPrint = true; prettyPrintIndent = "  " }

private const val NOT_OURS = "Это не файл конфигурации маршрутизации SenAWG"
private const val BROKEN_JSON = "Не удалось разобрать JSON — проверьте запятые и кавычки"
private const val TOO_BIG = "Файл больше 1 МБ"
private const val BAD_RULES = "Не читаются правила маршрутизации — проверьте строки правил"

/**
 * The routing rules as the file «Экспорт» writes: a bundle with the desktop's keys in its order and the nested
 * routing shape [RoutingSettingsSerializer] writes, pretty-printed.
 */
fun exportBundle(routing: RoutingSettings, exportedAt: Long = System.currentTimeMillis()): String =
    bundleJson.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("format", ROUTING_BUNDLE_FORMAT)
            put("version", ROUTING_BUNDLE_VERSION)
            put("exportedAt", exportedAt)
            put("routing", bundleJson.encodeToJsonElement(RoutingSettings.serializer(), routing))
        },
    )

/**
 * What a picked file holds: a bundle of ours, checked against another application's file and a newer build; or an
 * object without `format`, taken whole as rules. Everything goes through [sanitizeRouting], so a file that would leave
 * the editor with unchecked text is refused here rather than later.
 */
fun readBundle(text: String): BundleRead {
    // The size is checked before anything is parsed: a file over the limit would only be read to be refused.
    if (text.encodeToByteArray().size > ROUTING_BUNDLE_MAX_BYTES) return BundleRead.Err(TOO_BIG)
    val element = try {
        bundleJson.parseToJsonElement(text)
    } catch (e: SerializationException) {
        return brokenJson(text, e)
    } catch (e: IllegalArgumentException) {
        return brokenJson(text, e)
    }
    val obj = element as? JsonObject ?: return BundleRead.Err(NOT_OURS)

    val format = obj["format"]
    if (format != null) {
        val name = (format as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (name != ROUTING_BUNDLE_FORMAT) {
            return BundleRead.Err(if (name == null) NOT_OURS else "$NOT_OURS: формат «$name»")
        }
        val version = when (val value = obj["version"]) {
            // A bundle without a version is the first one: the desktop wrote 1 from the start.
            null -> ROUTING_BUNDLE_VERSION
            else -> (value as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()
                ?: return BundleRead.Err("Не читается версия файла маршрутизации")
        }
        if (version > ROUTING_BUNDLE_VERSION) {
            return BundleRead.Err("Файл из более новой версии SenAWG — обновите приложение")
        }
        val routing = obj["routing"] ?: return BundleRead.Err("В файле нет правил маршрутизации")
        return sanitize(routing)
    }
    return sanitize(obj)
}

private fun sanitize(routing: JsonElement): BundleRead =
    sanitizeRouting(routing)?.let { BundleRead.Ok(it) } ?: BundleRead.Err(BAD_RULES)

private val LINE_COLUMN = Regex("line\\s+(\\d+)\\s*,?\\s*column\\s+(\\d+)", RegexOption.IGNORE_CASE)
private val OFFSET = Regex("offset\\s+(\\d+)", RegexOption.IGNORE_CASE)

/**
 * kotlinx.serialization names the character an input broke at by offset, not by line; some messages carry line and
 * column outright. Both are read here, and the offset is turned into the line and column a person counts (from 1).
 */
private fun brokenJson(text: String, error: Exception): BundleRead.Err {
    val message = error.message.orEmpty()
    LINE_COLUMN.find(message)?.let { match ->
        return BundleRead.Err(BROKEN_JSON, match.groupValues[1].toInt(), match.groupValues[2].toInt())
    }
    val offset = OFFSET.find(message)?.groupValues?.get(1)?.toIntOrNull()
    if (offset != null) {
        val (line, column) = positionAt(text, offset)
        return BundleRead.Err(BROKEN_JSON, line, column)
    }
    return BundleRead.Err(BROKEN_JSON)
}

/** The 1-based line and column of a 0-based offset, as far as the text has been read. */
private fun positionAt(text: String, offset: Int): Pair<Int, Int> {
    val stop = offset.coerceIn(0, text.length)
    var line = 1
    var column = 1
    for (i in 0 until stop) {
        if (text[i] == '\n') {
            line += 1
            column = 1
        } else {
            column += 1
        }
    }
    return line to column
}
