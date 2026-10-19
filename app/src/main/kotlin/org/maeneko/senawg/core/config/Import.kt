package org.maeneko.senawg.core.config

private val INTERFACE_SECTION = Regex("(?im)^\\s*\\[Interface]")

/**
 * What the «Добавить сервер» field accepts: a vpn:// link (Amnezia's own export) or the text of a .conf file. The
 * messages are the desktop's; sen:// master keys come with the next version of the Android app.
 */
fun parseImport(text: String, name: String? = null): ParsedTunnel {
    val t = text.trim()
    return when {
        t.startsWith("sen://", ignoreCase = true) -> throw VpnLinkError("Мастер-ключи sen:// в приложении для Android появятся в следующей версии")
        INTERFACE_SECTION.containsMatchIn(t) -> parseWgConfig(t, name = name?.trim()?.takeIf { it.isNotEmpty() } ?: "AmneziaWG")
        else -> parseVpnLink(t, name)
    }
}
