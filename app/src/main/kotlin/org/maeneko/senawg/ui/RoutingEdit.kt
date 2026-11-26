package org.maeneko.senawg.ui

import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.data.RoutingProfilesStore
import org.maeneko.senawg.data.SettingsStore

/**
 * A change of the rules by hand — a list, the advanced editor. The store has the last word: a line that does not parse
 * yet leaves the previous rules in force, and the text of the field lives on in the editor, not in the settings. Only an
 * edit the store actually took takes the active set out of force, so a half-typed line does not make the chip stop
 * saying which set is in force while the very same rules still are.
 *
 * @return true when the rules changed.
 */
fun applyManualRouting(
    settings: SettingsStore,
    profiles: RoutingProfilesStore,
    change: (RoutingSettings) -> RoutingSettings,
): Boolean {
    val before = settings.current().routing
    val next = change(before)
    if (next == before) return false
    settings.update { it.copy(routing = next) }
    // The store keeps the previous rules when a line does not parse: then nothing changed, and the set stays in force.
    if (settings.current().routing == before) return false
    settings.update { it.copy(activeRoutingSet = null) }
    if (profiles.active() != null) profiles.setActive(null)
    return true
}
