package org.maeneko.senawg.core.log

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.maeneko.senawg.core.config.redact

const val MAX_LOG_ENTRIES = 1000

@Serializable
enum class LogLevel {
    @SerialName("debug") DEBUG,
    @SerialName("info") INFO,
    @SerialName("warn") WARN,
    @SerialName("error") ERROR,
}

enum class LogSource { APP, TUNNEL }

data class LogEntry(val id: Long, val ts: Long, val level: LogLevel, val source: LogSource, val message: String)

data class LogDraft(val level: LogLevel, val source: LogSource, val message: String)

/** In-memory ring buffer of the journal. Every line passes through redact(), so no key can reach the screen, a report or logcat. */
class LogStore(private val now: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private var nextId = 1L
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries

    fun add(level: LogLevel, source: LogSource, message: String) = addMany(listOf(LogDraft(level, source, message)))
    fun info(message: String) = add(LogLevel.INFO, LogSource.APP, message)
    fun warn(message: String) = add(LogLevel.WARN, LogSource.APP, message)
    fun error(message: String) = add(LogLevel.ERROR, LogSource.APP, message)

    fun addMany(drafts: List<LogDraft>) {
        if (drafts.isEmpty()) return
        synchronized(lock) {
            val ts = now()
            val created = drafts.map { LogEntry(nextId++, ts, it.level, it.source, redact(it.message)) }
            val all = _entries.value + created
            _entries.value = if (all.size > MAX_LOG_ENTRIES) all.subList(all.size - MAX_LOG_ENTRIES, all.size) else all
        }
    }

    fun list(source: LogSource? = null): List<LogEntry> =
        _entries.value.let { all -> if (source == null) all else all.filter { it.source == source } }

    fun clear() {
        _entries.value = emptyList()
    }
}

fun formatEntry(e: LogEntry): String {
    val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(e.ts))
    return "$stamp [${e.source.name.lowercase()}] ${e.level.name.padEnd(5)} ${e.message}"
}

fun formatEntries(entries: List<LogEntry>): String = entries.joinToString("\n", transform = ::formatEntry)

/** How long an identical warning or error is counted instead of written again. */
const val REPEAT_WINDOW_MS = 30_000L

/**
 * Collapses a daemon's repeated warnings and errors. When the network breaks under it, amneziawg-go writes the same
 * «Failed to send» line for every packet — enough to push everything else out of the journal. The first one is written
 * as is; the repeats are counted and written as one line per window while they go on. Debug and info lines always
 * pass: their sequence is what a reader follows.
 */
class RepeatFilter(private val windowMs: Long = REPEAT_WINDOW_MS) {
    private class Seen(val draft: LogDraft, var until: Long, var count: Int)

    private val seen = LinkedHashMap<String, Seen>()

    @Synchronized
    fun filter(drafts: List<LogDraft>, now: Long): List<LogDraft> {
        val out = flush(now).toMutableList()
        for (d in drafts) {
            if (d.level != LogLevel.WARN && d.level != LogLevel.ERROR) {
                out += d
                continue
            }
            val key = "${d.source}\u0000${d.level}\u0000${d.message}"
            val entry = seen[key]
            if (entry != null) {
                entry.count++
            } else {
                seen[key] = Seen(d, now + windowMs, 0)
                out += d
            }
        }
        return out
    }

    /** Summaries of windows that have ended. A window with repeats starts the next one; a quiet one ends. */
    private fun flush(now: Long): List<LogDraft> {
        val out = mutableListOf<LogDraft>()
        val it = seen.entries.iterator()
        while (it.hasNext()) {
            val (_, e) = it.next()
            if (now < e.until) continue
            if (e.count == 0) {
                it.remove()
                continue
            }
            val seconds = Math.round((now - e.until + windowMs) / 1000.0)
            out += e.draft.copy(message = "${e.draft.message} — повторов за $seconds с: ${e.count}")
            e.count = 0
            e.until = now + windowMs
        }
        return out
    }
}

enum class LogFilter { ALL, APP, TUNNEL }

fun filterLogs(entries: List<LogEntry>, filter: LogFilter): List<LogEntry> = when (filter) {
    LogFilter.ALL -> entries
    LogFilter.APP -> entries.filter { it.source == LogSource.APP }
    LogFilter.TUNNEL -> entries.filter { it.source == LogSource.TUNNEL }
}

fun formatTime(ts: Long): String = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(ts))

/** The first entry of a run of identical ones and how many there were. */
class LogRun(val entry: LogEntry, val count: Int)

/** Consecutive entries with the same source, level and message become one run with a counter. */
fun collapseRepeats(entries: List<LogEntry>): List<LogRun> {
    val runs = ArrayList<LogRun>()
    for (e in entries) {
        val last = runs.lastOrNull()
        if (last != null && last.entry.source == e.source && last.entry.level == e.level && last.entry.message == e.message) {
            runs[runs.lastIndex] = LogRun(last.entry, last.count + 1)
        } else {
            runs += LogRun(e, 1)
        }
    }
    return runs
}
