package org.maeneko.senawg.data

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import org.maeneko.senawg.core.routing.RoutingSettings

/** One named set of routing rules: the whole [RoutingSettings], as it was when it was saved. */
@Serializable
data class RoutingProfile(val name: String, val savedAt: Long, val routing: RoutingSettings)

/** The answer of the changes below: the reason a name was refused, or nothing to say. */
sealed interface ProfileResult {
    data object Ok : ProfileResult
    data class Err(val message: String) : ProfileResult
}

/** The file's shape; [RoutingProfilesStore] reads it piece by piece, so the class is here for the format's sake. */
@Serializable
private data class RoutingProfilesFile(
    val version: Int = PROFILES_VERSION,
    val active: String? = null,
    val items: List<RoutingProfile> = emptyList(),
)

const val PROFILES_VERSION = 1
const val MAX_PROFILE_NAME = 40

/**
 * The named sets of routing rules in `routing-profiles.json`, next to `settings.json`.
 *
 * The file is read item by item: one set that does not parse loses itself only, and an unknown newer `version` makes the
 * store ignore the file rather than guess at its shape. A set that is active is named here rather than looked up through
 * settings.json, so the name and the sets cannot disagree after a rename.
 */
class RoutingProfilesStore(dir: File) {
    private val file = JsonFile(File(dir, "routing-profiles.json"), RoutingProfilesFile.serializer()) { RoutingProfilesFile() }

    private val loaded = read()
    private val _profiles = MutableStateFlow(loaded.items)
    val flow: StateFlow<List<RoutingProfile>> = _profiles
    private val _active = MutableStateFlow(loaded.active)

    fun current(): List<RoutingProfile> = _profiles.value

    /** The name of the set in force; null when everything goes by `settings.routing`. */
    fun active(): String? = _active.value

    /** A set by name, trimmed and in any case. */
    fun find(name: String): RoutingProfile? {
        val key = name.trim().lowercase()
        return _profiles.value.find { it.name.trim().lowercase() == key }
    }

    /** A new set with [name]; a name that is already taken (in any case) is refused, as is an empty or a long one. */
    @Synchronized
    fun save(name: String, routing: RoutingSettings): ProfileResult {
        val clean = name.trim()
        validate(clean)?.let { return ProfileResult.Err(it) }
        if (find(clean) != null) return ProfileResult.Err(taken(clean))
        val next = _profiles.value + RoutingProfile(clean, System.currentTimeMillis(), routing)
        return commit(next, _active.value)
    }

    /**
     * Overwrites [original] with [name] and [routing]: the form's «Сохранить» for an existing set.
     * [name] may equal [original] or be a new one (a rename in the same step); a name taken by another set is refused.
     * The active set follows the rename.
     */
    @Synchronized
    fun replace(original: String, name: String, routing: RoutingSettings): ProfileResult {
        val source = find(original) ?: return ProfileResult.Err(missing(original))
        val clean = name.trim()
        validate(clean)?.let { return ProfileResult.Err(it) }
        val key = clean.lowercase()
        if (_profiles.value.any { it.name != source.name && it.name.trim().lowercase() == key }) {
            return ProfileResult.Err(taken(clean))
        }
        val next = _profiles.value.map {
            if (it.name == source.name) RoutingProfile(clean, System.currentTimeMillis(), routing) else it
        }
        val active = _active.value?.let { if (sameName(it, source.name)) clean else it }
        return commit(next, active)
    }

    @Synchronized
    fun rename(from: String, to: String): ProfileResult {
        val source = find(from) ?: return ProfileResult.Err(missing(from))
        val clean = to.trim()
        validate(clean)?.let { return ProfileResult.Err(it) }
        val key = clean.lowercase()
        if (_profiles.value.any { it.name != source.name && it.name.trim().lowercase() == key }) {
            return ProfileResult.Err(taken(clean))
        }
        val next = _profiles.value.map { if (it.name == source.name) it.copy(name = clean) else it }
        val active = _active.value?.let { if (sameName(it, source.name)) clean else it }
        return commit(next, active)
    }

    @Synchronized
    fun delete(name: String): ProfileResult {
        val target = find(name) ?: return ProfileResult.Err(missing(name))
        val next = _profiles.value.filter { it.name != target.name }
        val active = _active.value?.takeUnless { sameName(it, target.name) }
        return commit(next, active)
    }

    /** `null` means «просто настройки»: no set is in force. A name that is not in the list is an error. */
    @Synchronized
    fun setActive(name: String?): ProfileResult {
        if (name == null) return commit(_profiles.value, null)
        val target = find(name) ?: return ProfileResult.Err(missing(name))
        return commit(_profiles.value, target.name)
    }

    private fun commit(items: List<RoutingProfile>, active: String?): ProfileResult = try {
        file.writeElement(document(items, active))
        _profiles.value = items
        _active.value = active
        ProfileResult.Ok
    } catch (e: Exception) {
        ProfileResult.Err("Не удалось сохранить наборы правил: ${e.message ?: "ошибка записи"}")
    }

    private data class Loaded(val items: List<RoutingProfile>, val active: String?)

    private fun read(): Loaded {
        val text = file.readRaw() ?: return Loaded(emptyList(), null)
        val document = runCatching { appJson.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return Loaded(emptyList(), null)
        val version = (document["version"] as? JsonPrimitive)?.intOrNull ?: PROFILES_VERSION
        if (version > PROFILES_VERSION) return Loaded(emptyList(), null)
        val profiles = LinkedHashMap<String, RoutingProfile>()
        for (element in (document["items"] as? JsonArray).orEmpty()) {
            val profile = runCatching { appJson.decodeFromJsonElement(RoutingProfile.serializer(), element) }.getOrNull() ?: continue
            val name = profile.name.trim().take(MAX_PROFILE_NAME)
            if (name.isEmpty()) continue
            val key = name.lowercase()
            if (key !in profiles) profiles[key] = profile.copy(name = name)
        }
        val wanted = (document["active"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
        val active = wanted?.takeIf { it.isNotEmpty() }?.let { profiles[it.lowercase()]?.name }
        return Loaded(profiles.values.toList(), active)
    }

    private fun document(items: List<RoutingProfile>, active: String?): JsonObject = buildJsonObject {
        put("version", PROFILES_VERSION)
        put("active", active?.let(::JsonPrimitive) ?: JsonNull)
        put("items", buildJsonArray {
            for (profile in items) add(appJson.encodeToJsonElement(RoutingProfile.serializer(), profile))
        })
    }

    private fun validate(name: String): String? = when {
        name.isEmpty() -> "Имя набора не может быть пустым"
        name.length > MAX_PROFILE_NAME -> "Имя набора — не длиннее $MAX_PROFILE_NAME символов"
        else -> null
    }

    private fun taken(name: String) = "Набор «$name» уже есть"
    private fun missing(name: String) = "Набора «${name.trim()}» нет"
}

private fun sameName(a: String, b: String): Boolean = a.trim().lowercase() == b.trim().lowercase()
