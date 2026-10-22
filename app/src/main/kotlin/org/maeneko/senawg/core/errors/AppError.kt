package org.maeneko.senawg.core.errors

/*
 * Errors from the catalog (ErrorCatalog.kt, the desktop's src/shared/errorCatalog.ts and docs/errors.md), as the desktop has
 * them in src/main/appError.ts: the message is «КОД: текст», what a screen shows; the detail — an HTTP status, an exception's or
 * the engine's own words — goes to the journal only.
 */

private val PARAM = Regex("\\{(\\w+)\\}")

/** The text with its `{parameters}` filled in; one left out stays as it is, braces and all. */
fun ErrorCode.message(params: Map<String, String> = emptyMap()): String =
    text.replace(PARAM) { m -> params[m.groupValues[1]] ?: m.value }

/** How an error travels to a screen: «КОД: текст» (split again by [splitErrorCode]). */
fun codedMessage(code: ErrorCode, params: Map<String, String> = emptyMap()): String = "${code.id}: ${code.message(params)}"

/**
 * An error of the catalog. Subclasses keep their own type for the code that catches them by it. [coded]: a message that arrived
 * as «КОД: текст» from elsewhere, kept as it came (its parameters are filled in already).
 */
open class AppError(
    val code: ErrorCode,
    params: Map<String, String> = emptyMap(),
    /** What only the journal gets. */
    val detail: String? = null,
    cause: Throwable? = null,
    coded: String? = null,
) : Exception(coded ?: codedMessage(code, params), cause) {
    override val message: String get() = super.message!!

    /** The text alone, without the code. */
    val text: String get() = splitErrorCode(message).text
}

/** A message split into its catalog code (null when it has none) and the text. */
data class CodedText(val code: ErrorCode?, val text: String)

private val CODE = Regex("^([A-Z][A-Z0-9]{2}-\\d{2}):\\s+")

/** A catalog code before the message («KEY-08: Достигнут лимит…»), split from the text. */
fun splitErrorCode(message: String): CodedText {
    val m = CODE.find(message) ?: return CodedText(null, message)
    val code = ErrorCode.of(m.groupValues[1]) ?: return CodedText(null, message)
    return CodedText(code, message.substring(m.range.last + 1))
}

private fun Throwable.words(): String = message ?: javaClass.simpleName

/**
 * A failure as a screen should see it: a catalog error stays as it is; anything else becomes [fallback] — ERR-00 unless the
 * caller knows better — with its own words kept as the detail for the journal.
 */
fun Throwable.asAppError(fallback: ErrorCode = ErrorCode.ERR_00): AppError {
    if (this is AppError) return this
    val code = splitErrorCode(words()).code
    return if (code != null) AppError(code, cause = this, coded = words()) else AppError(fallback, detail = words(), cause = this)
}

/** What a screen shows for a failure: «КОД: текст». */
fun Throwable.shownMessage(fallback: ErrorCode = ErrorCode.ERR_00): String = asAppError(fallback).message

/** The journal line for a failure: «[КОД] текст · подробности». */
fun failureLine(e: Throwable, fallback: ErrorCode = ErrorCode.ERR_00): String {
    val err = e.asAppError(fallback)
    return "[${err.code.id}] ${err.text}" + (err.detail?.let { " · $it" } ?: "")
}

/** A journal line for a code with the details only the journal gets: «[КОД] текст» or «[КОД] подробности». */
fun logMessage(code: ErrorCode, detail: String? = null, params: Map<String, String> = emptyMap()): String =
    "[${code.id}] ${detail ?: code.message(params)}"

/**
 * A failure on its way to a screen: into [log] as «[КОД] текст · подробности», back as «КОД: текст» — what the desktop's IPC
 * handler does with everything the window asked for.
 */
fun Throwable.reported(log: org.maeneko.senawg.core.log.LogStore, fallback: ErrorCode = ErrorCode.ERR_00): String {
    val err = asAppError(fallback)
    log.error(failureLine(err))
    return err.message
}
