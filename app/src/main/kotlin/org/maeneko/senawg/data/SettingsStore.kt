package org.maeneko.senawg.data

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.sanitized

/** How long the last change waits before it is written: a slider changes on every frame, the file once a gesture. */
const val WRITE_DELAY_MS = 250L

class SettingsStore(dir: File) {
    private val file = JsonFile(File(dir, "settings.json"), UiSettings.serializer()) { UiSettings() }
    private val _settings = MutableStateFlow(file.read().sanitized())
    val flow: StateFlow<UiSettings> = _settings

    /**
     * The value changes at once, the file a beat later and on another thread: writing JSON on the frame of every
     * slider tick is what made the sliders stutter.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = MutableStateFlow<UiSettings?>(null)

    init {
        scope.launch { pending.filterNotNull().collectLatest { delay(WRITE_DELAY_MS); file.write(it) } }
    }

    fun current(): UiSettings = _settings.value

    fun update(change: (UiSettings) -> UiSettings) {
        val next = change(_settings.value).sanitized()
        _settings.value = next
        pending.value = next
    }

    /** Writes what the screen shows right now, without waiting for the beat. */
    fun flush() {
        file.write(_settings.value)
    }
}
