package org.maeneko.senawg.core.config

// WireGuard keys are 32 bytes: 44-char base64 (ends in "=") or 64-char hex in UAPI. A sen:// link carries the secret
// that registers a device, with the MA7 login after its «#»; a login alone opens the account's keys, with the access
// token after its dot. None of these may reach the journal, a report or logcat.
private val KEY_PATTERNS = listOf(
    Regex("[A-Za-z0-9+/]{43}="),
    Regex("\\b[0-9a-fA-F]{64}\\b"),
    Regex("sen://[A-Za-z0-9_-]+(?:#[A-Za-z0-9_.-]*)?", RegexOption.IGNORE_CASE),
    Regex("\\bma7_[0-9a-f]{6}(?:\\.[0-9a-z]{16})?\\b", RegexOption.IGNORE_CASE),
)

fun redact(message: String): String = KEY_PATTERNS.fold(message) { text, re -> re.replace(text, "[ключ скрыт]") }
