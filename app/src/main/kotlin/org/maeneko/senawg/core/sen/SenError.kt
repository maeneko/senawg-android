package org.maeneko.senawg.core.sen

/** What the server refused with (its own error codes) or why the exchange did not happen at all. */
enum class SenErrorCode(val message: String) {
    NETWORK("Сервер подписки недоступен"),
    BAD_RESPONSE("Сервер подписки ответил не так, как ожидалось"),
    BAD_SIGNATURE("Ответ сервера не прошёл проверку подписи — ссылка выдана другим сервером или ответ подменён"),
    PIN_MISMATCH("Сертификат сервера не совпадает с тем, что записан в ключе"),
    BAD_REQUEST("Сервер отклонил запрос"),
    UNAUTHORIZED("Сервер не узнал это устройство"),
    DEVICE_LIMIT("Достигнут лимит устройств для этого мастер-ключа"),
    NOT_FOUND("Мастер-ключ не найден или отозван"),
    REVOKED("Доступ этого устройства отозван"),
    CONFLICT("Ключи устройства уже заняты, попробуйте ещё раз"),
    RATE_LIMITED("Слишком много запросов, попробуйте позже"),
    UNAVAILABLE("Сервер сейчас не может ответить, попробуйте позже"),
}

class SenError(val code: SenErrorCode, detail: String? = null) :
    Exception(if (detail.isNullOrEmpty()) code.message else "${code.message} ($detail)")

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
