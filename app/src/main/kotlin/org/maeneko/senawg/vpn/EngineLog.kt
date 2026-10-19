package org.maeneko.senawg.vpn

import org.maeneko.senawg.core.log.LogDraft
import org.maeneko.senawg.core.log.LogLevel
import org.maeneko.senawg.core.log.LogSource
import org.maeneko.senawg.core.log.LogStore
import org.maeneko.senawg.core.log.RepeatFilter

/** The daemon's lines into the journal: verbose ones as debug, errors as errors, a flood of identical ones as one. */
class EngineLog(private val log: LogStore, private val now: () -> Long = System::currentTimeMillis) {
    private val filter = RepeatFilter()

    fun line(level: Int, text: String) {
        val draft = LogDraft(if (level >= 1) LogLevel.ERROR else LogLevel.DEBUG, LogSource.TUNNEL, text.trim())
        log.addMany(filter.filter(listOf(draft), now()))
    }
}
