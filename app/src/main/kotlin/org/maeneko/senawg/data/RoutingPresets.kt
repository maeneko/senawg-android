package org.maeneko.senawg.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.maeneko.senawg.core.routing.BundleRead
import org.maeneko.senawg.core.routing.androidRoutingKey
import org.maeneko.senawg.core.routing.readBundle

/**
 * A set that ships with the application: the file in `assets/<asset>`, and the [revision] it was built at. Raising it
 * is what brings the set to the phones that already have it — a phone remembers the revision it installed.
 */
data class RoutingPreset(val name: String, val asset: String, val revision: Int)

val ROUTING_PRESETS = listOf(RoutingPreset("Россия", "routing/rossiya.json", revision = 2))

/** The revision written inside a shipped file; the tests use it to keep [ROUTING_PRESETS] honest. */
fun presetRevision(text: String): Int = runCatching {
    val obj = appJson.parseToJsonElement(text) as? JsonObject ?: return@runCatching 1
    (obj["revision"] as? JsonPrimitive)?.intOrNull ?: 1
}.getOrDefault(1)

/**
 * Adds the sets that ship with the application, and brings the ones already there up to the build's revision.
 *
 * [revisions] is what the settings remember per name, so a set that is current is not even read, and a set the person
 * deleted stays deleted. A set under the same name holding other rules — an older build of this one, or the person's
 * own edits — is replaced, and what was there is kept beside it as ««Россия» (прежняя)», so nothing is lost. Nothing
 * here changes the rules in force: the sets are only added or refreshed in the list.
 */
fun seedRoutingPresets(
    profiles: RoutingProfilesStore,
    read: (String) -> String?,
    revisions: () -> Map<String, Int>,
    remember: (String, Int) -> Unit,
    log: (String) -> Unit,
) {
    for (preset in ROUTING_PRESETS) {
        val known = revisions()[preset.name] ?: 0
        if (known >= preset.revision) continue
        // Gone and known to the settings: the person deleted it, and a new build is no reason to bring it back.
        if (known > 0 && profiles.find(preset.name) == null) continue
        val text = read(preset.asset)
        if (text == null) {
            log("Встроенный набор «${preset.name}» не найден")
            continue
        }
        val routing = when (val bundle = readBundle(text)) {
            is BundleRead.Ok -> bundle.routing
            is BundleRead.Err -> {
                log("Встроенный набор «${preset.name}» не прочитан: ${bundle.message}")
                continue
            }
        }
        val existing = profiles.find(preset.name)
        if (existing == null) {
            when (val result = profiles.save(preset.name, routing)) {
                is ProfileResult.Ok -> remember(preset.name, preset.revision)
                is ProfileResult.Err -> log("Встроенный набор «${preset.name}» не сохранён: ${result.message}")
            }
            continue
        }
        if (androidRoutingKey(existing.routing) != androidRoutingKey(routing)) {
            val kept = "${existing.name} (прежняя)"
            if (profiles.find(kept) == null) when (val copy = profiles.save(kept, existing.routing)) {
                is ProfileResult.Ok -> Unit
                is ProfileResult.Err -> log("Прежний набор «${existing.name}» не сохранён: ${copy.message}")
            }
        }
        when (val result = profiles.replace(existing.name, preset.name, routing)) {
            is ProfileResult.Ok -> {
                remember(preset.name, preset.revision)
                log("Встроенный набор «${preset.name}» обновлён до ревизии ${preset.revision}")
            }

            is ProfileResult.Err -> log("Встроенный набор «${preset.name}» не обновлён: ${result.message}")
        }
    }
}
