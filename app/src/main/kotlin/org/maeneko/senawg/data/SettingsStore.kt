package org.maeneko.senawg.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.maeneko.senawg.core.log.LogStore
import org.maeneko.senawg.core.routing.ROUTING_DEFAULTS
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.sanitizeRouting
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.sanitized

/** How long the last change waits before it is written: a slider changes on every frame, the file once a gesture. */
const val WRITE_DELAY_MS = 250L

/**
 * The settings file. It is read as a JSON object first and only then decoded: routing has two stored shapes, and a file
 * from an older build must be migrated instead of throwing the whole [UiSettings] away (which a plain
 * `decodeFromString` would do silently, and the next write would make permanent).
 */
class SettingsStore(dir: File, private val log: LogStore? = null) {
    private val source = File(dir, "settings.json")

    /** The flat file as it was before the nested routing was written; the way back to a 0.9.2 build. */
    private val backup = File(dir, "settings.v1.bak")
    private val file = JsonFile(source, UiSettings.serializer()) { UiSettings() }

    /** Routing this build could not read: kept in the file as it is until the person changes the rules. */
    @Volatile private var unreadRouting: JsonElement? = null

    /** A routing change the person made: only then may the read-only routing be replaced. */
    @Volatile private var routingTouched = false

    private val _routingUnread = MutableStateFlow(false)

    /** True when `settings.json` holds routing this build could not read: it is kept as it is and not applied. */
    val routingUnread: StateFlow<Boolean> = _routingUnread

    private val _settings = MutableStateFlow(read())
    val flow: StateFlow<UiSettings> = _settings

    /**
     * The value changes at once, the file a beat later and on another thread: writing JSON on the frame of every
     * slider tick is what made the sliders stutter.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = MutableStateFlow<UiSettings?>(null)

    init {
        scope.launch { pending.filterNotNull().collectLatest { delay(WRITE_DELAY_MS); write(it) } }
    }

    fun current(): UiSettings = _settings.value

    fun update(change: (UiSettings) -> UiSettings) {
        val before = _settings.value
        val changed = change(before)
        val sanitized = changed.sanitized()
        // A half-typed line is not a reason to forget the rules that were there: the editor keeps the text it was
        // given, the settings and the tunnel keep the last readable routing until the whole line parses.
        val next = when {
            changed.routing == before.routing -> sanitized
            sanitizeRouting(appJson.encodeToJsonElement(RoutingSettings.serializer(), changed.routing)) != null -> sanitized
            else -> sanitized.copy(routing = before.routing)
        }
        if (next.routing != before.routing) routingTouched = true
        _settings.value = next
        pending.value = next
    }

    /** Writes what the screen shows right now, without waiting for the beat. */
    fun flush() {
        write(_settings.value)
    }

    /** Reads the document piece by piece: everything except routing first, then the routing through its two-shape reader. */
    private fun read(): UiSettings {
        val text = file.readRaw() ?: return UiSettings().sanitized()
        val document = runCatching { appJson.parseToJsonElement(text) }.getOrNull()
        val obj = document as? JsonObject
        if (obj == null) {
            log?.warn("settings.json: файл не читается, взяты умолчания")
            return UiSettings().sanitized()
        }
        val rest = JsonObject(obj - "routing")
        val element = obj["routing"]
        val base = runCatching { appJson.decodeFromJsonElement(UiSettings.serializer(), rest) }.getOrNull()
        if (base == null) {
            // The rest of the settings are unreadable, but the routing may still be: recover it before the defaults
            // are shown, and keep an unreadable one in the file rather than replacing it.
            log?.warn("settings.json: настройки не читаются")
            val routing = sanitizeRouting(element)
            if (routing != null) return UiSettings(routing = routing).sanitized()
            if (element != null) {
                unreadRouting = element
                _routingUnread.value = true
            }
            return UiSettings().sanitized()
        }
        if (element == null) return base.sanitized()
        val routing = sanitizeRouting(element)
        if (routing == null) {
            unreadRouting = element
            _routingUnread.value = true
            log?.warn("settings.json: правила маршрутизации не читаются — файл оставлен как есть")
            return base.copy(routing = ROUTING_DEFAULTS).sanitized()
        }
        return base.copy(routing = routing).sanitized()
    }

    @Synchronized
    private fun write(value: UiSettings) {
        ensureBackup()
        val raw = unreadRouting
        var document = appJson.encodeToJsonElement(UiSettings.serializer(), value).jsonObject
        // The person has not touched the rules: put the unreadable routing back untouched rather than the defaults.
        if (raw != null && !routingTouched) document = JsonObject(document + ("routing" to raw))
        file.writeElement(document)
        if (raw != null && routingTouched) {
            unreadRouting = null
            _routingUnread.value = false
        }
    }

    /** The first write over an old file keeps it: a downgrade can restore it by hand. Never overwrites an existing copy. */
    private fun ensureBackup() {
        if (backup.exists() || !source.exists()) return
        val text = file.readRaw() ?: return
        if (!isOldShape(text)) return
        try {
            Files.copy(source.toPath(), backup.toPath())
        } catch (_: Exception) {
            log?.warn("settings.json: не удалось сохранить копию settings.v1.bak")
        }
    }

    /** True when the document still has the flat routing 0.9.2 wrote (text lists, no nested groups). */
    private fun isOldShape(text: String): Boolean {
        val document = runCatching { appJson.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return false
        val routing = document["routing"] as? JsonObject ?: return false
        if (routing["through"] is JsonObject || routing["bypass"] is JsonObject || routing["block"] is JsonObject) return false
        if ((routing["simple"] as? JsonObject)?.get("sites") is JsonArray) return false
        if ((routing["rules"] as? JsonArray)?.any { (it as? JsonObject)?.get("lines") is JsonArray } == true) return false
        return true
    }
}
