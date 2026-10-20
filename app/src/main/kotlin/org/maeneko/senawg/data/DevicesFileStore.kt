package org.maeneko.senawg.data

import java.io.File
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.maeneko.senawg.core.sen.CachedDevices

/** The last device list of each master key in `devices.json`, so «Ключ» has something to show from the first frame after a restart. */
class DevicesFileStore(dir: File) {
    private val file = JsonFile(File(dir, "devices.json"), MapSerializer(String.serializer(), CachedDevices.serializer())) { emptyMap() }

    fun get(id: String): CachedDevices? = file.read()[id]
    fun put(id: String, entry: CachedDevices) = file.write(file.read() + (id to entry))
    fun remove(id: String) = file.write(file.read() - id)
}
