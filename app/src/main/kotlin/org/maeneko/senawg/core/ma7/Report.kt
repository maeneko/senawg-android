package org.maeneko.senawg.core.ma7

import org.maeneko.senawg.core.format.endpointHost
import org.maeneko.senawg.core.log.LogEntry
import org.maeneko.senawg.core.log.formatEntries

/** How far back the journal attached to a «Репорт» goes: the half hour in which the trouble happened. */
const val REPORT_LOGS_WINDOW_MS = 30 * 60_000L

/** The longest «Репорт» text MA7 takes. */
const val REPORT_MESSAGE_MAX = 4000

/** How much of the journal goes with a report: its tail, as MA7 keeps it. */
const val REPORT_LOGS_MAX = 300_000

class ReportTunnel(val name: String, val endpoint: String)

/** What a «Репорт» is put together from: the person's choices and what this device knows. */
class ReportSource(
    val message: String,
    /** The server the person picked; null — not about a server. */
    val tunnel: ReportTunnel?,
    /** The whole journal: only its last [REPORT_LOGS_WINDOW_MS] go, and only with [withLogs]. */
    val entries: List<LogEntry>,
    val now: Long,
    val appVersion: String,
    /** What the device is; sent only with [withDevice]. */
    val systemInfo: String,
    val withLogs: Boolean,
    val withDevice: Boolean,
)

/** The report exactly as it will go to MA7, and how many journal lines went in (for the review step to say). */
class BuiltReport(val report: Ma7Report, val logEntries: Int)

fun buildReport(s: ReportSource): BuiltReport {
    val since = s.now - REPORT_LOGS_WINDOW_MS
    val recent = if (s.withLogs) s.entries.filter { it.ts >= since } else emptyList()
    val journal = formatEntries(recent)
    return BuiltReport(
        Ma7Report(
            message = s.message,
            server = s.tunnel?.let { "${it.name} (${endpointHost(it.endpoint)})" },
            logs = journal.takeIf { it.isNotEmpty() }?.takeLast(REPORT_LOGS_MAX),
            appVersion = s.appVersion,
            systemInfo = if (s.withDevice) s.systemInfo else null,
        ),
        recent.size,
    )
}
