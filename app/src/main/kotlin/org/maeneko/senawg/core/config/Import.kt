package org.maeneko.senawg.core.config

private val INTERFACE_SECTION = Regex("(?im)^\\s*\\[Interface]")

/**
 * What the «Добавить сервер» field accepts: a vpn:// link (Amnezia's own export) or the text of a .conf file. The
 * messages are the desktop's. A sen:// master key is not a tunnel: it goes through the SenManager.
 */
fun parseImport(text: String, name: String? = null): ParsedTunnel {
    val t = text.trim()
    return when {
        INTERFACE_SECTION.containsMatchIn(t) -> parseWgConfig(t, name = name?.trim()?.takeIf { it.isNotEmpty() } ?: "AmneziaWG")
        else -> parseVpnLink(t, name)
    }
}
