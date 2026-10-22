package org.maeneko.senawg.core.sen

import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode

/** What the server refused with (its own error codes) or why the exchange did not happen at all. */
enum class SenErrorCode(
    /** Its place in the error catalog. */
    val catalog: ErrorCode,
) {
    NETWORK(ErrorCode.KEY_01),
    BAD_RESPONSE(ErrorCode.KEY_02),
    BAD_SIGNATURE(ErrorCode.KEY_04),
    PIN_MISMATCH(ErrorCode.KEY_05),
    BAD_REQUEST(ErrorCode.KEY_06),
    UNAUTHORIZED(ErrorCode.KEY_07),
    DEVICE_LIMIT(ErrorCode.KEY_08),
    NOT_FOUND(ErrorCode.KEY_09),
    REVOKED(ErrorCode.KEY_10),
    CONFLICT(ErrorCode.KEY_11),
    RATE_LIMITED(ErrorCode.KEY_12),
    UNAVAILABLE(ErrorCode.KEY_13),
}

/**
 * [server] is what the server said, and what the logic goes by; the screen shows the catalog's text. [shown]: another
 * catalog code for the same server code, when the reason is this device's own (a key lost here, not refused there).
 */
class SenError(val server: SenErrorCode, detail: String? = null, shown: ErrorCode? = null) :
    AppError(shown ?: server.catalog, detail = detail)

/** The server's own words for a refusal. */
internal val SERVER_ERRORS = mapOf(
    "bad_request" to SenErrorCode.BAD_REQUEST,
    "unauthorized" to SenErrorCode.UNAUTHORIZED,
    "device_limit" to SenErrorCode.DEVICE_LIMIT,
    "not_found" to SenErrorCode.NOT_FOUND,
    // 410: the device is gone for good (unbound in the panel, or its master key deleted).
    "revoked" to SenErrorCode.REVOKED,
    "conflict" to SenErrorCode.CONFLICT,
    "rate_limited" to SenErrorCode.RATE_LIMITED,
    "unavailable" to SenErrorCode.UNAVAILABLE,
)
