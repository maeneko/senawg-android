package org.maeneko.senawg.data

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.sanitized

class SettingsStore(dir: File) {
    private val file = JsonFile(File(dir, "settings.json"), UiSettings.serializer()) { UiSettings() }
    private val _settings = MutableStateFlow(file.read().sanitized())
    val flow: StateFlow<UiSettings> = _settings

    fun current(): UiSettings = _settings.value

    @Synchronized
    fun update(change: (UiSettings) -> UiSettings) {
        val next = change(_settings.value).sanitized()
        file.write(next)
        _settings.value = next
    }
}
