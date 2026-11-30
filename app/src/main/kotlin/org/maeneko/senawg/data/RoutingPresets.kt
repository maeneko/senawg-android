package org.maeneko.senawg.data

import org.maeneko.senawg.core.routing.BundleRead
import org.maeneko.senawg.core.routing.readBundle

/** Имена наборов, которые приходят с приложением: файл в `assets/routing/<slug>.json`. */
data class RoutingPreset(val name: String, val asset: String)

val ROUTING_PRESETS = listOf(RoutingPreset("Россия", "routing/rossiya.json"))

/**
 * Adds the sets that ship with the application, once per install and once per upgrade from a build without them.
 *
 * A set already saved under the same name is left alone: the person may have edited it. A set that is deleted stays
 * deleted — [seeded] is set even when an asset cannot be read, so a broken file does not retry on every start. Nothing
 * here changes the rules in force: the presets are only added to the list.
 */
fun seedRoutingPresets(
    profiles: RoutingProfilesStore,
    read: (String) -> String?,
    seeded: () -> Boolean,
    markSeeded: () -> Unit,
    log: (String) -> Unit,
) {
    if (seeded()) return
    for (preset in ROUTING_PRESETS) {
        if (profiles.find(preset.name) != null) continue
        val text = read(preset.asset)
        if (text == null) {
            log("Встроенный набор «${preset.name}» не найден")
            continue
        }
        when (val bundle = readBundle(text)) {
            is BundleRead.Ok -> when (val result = profiles.save(preset.name, bundle.routing)) {
                is ProfileResult.Ok -> Unit
                is ProfileResult.Err -> log("Встроенный набор «${preset.name}» не сохранён: ${result.message}")
            }

            is BundleRead.Err -> log("Встроенный набор «${preset.name}» не прочитан: ${bundle.message}")
        }
    }
    markSeeded()
}
