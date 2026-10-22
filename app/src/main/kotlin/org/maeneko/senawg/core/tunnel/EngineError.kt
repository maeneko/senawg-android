package org.maeneko.senawg.core.tunnel

import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode

/**
 * The engine (engine/mobile) fails in its own words; the screen gets the catalog's (docs/errors.md), the journal those words. What
 * the engine checks again after the app — routing parameters, a rule — is SenAWG's own bug when it fails there.
 */
fun engineError(e: Throwable): AppError {
    val words = e.message ?: e.javaClass.simpleName
    val code = when {
        "исключить сокет" in words -> ErrorCode.NET_04
        "DNS-сервер" in words -> ErrorCode.RTE_15
        words.startsWith("параметры маршрутизации") || words.startsWith("правило ") || words.startsWith("регулярное выражение") -> ErrorCode.RTE_14
        "маршрут" in words || "интерфейс" in words -> ErrorCode.RTE_17
        else -> ErrorCode.TUN_17
    }
    return AppError(code, detail = words, cause = e)
}
