package org.maeneko.senawg.core.settings

import java.net.InetAddress
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.maeneko.senawg.core.routing.ROUTING_DEFAULTS
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.sanitizeRouting

@Serializable
enum class TrafficView {
    @SerialName("total") TOTAL,
    @SerialName("split") SPLIT,
    @SerialName("hidden") HIDDEN,
}

/** decimal: 1 МБ = 1000 КБ; binary: 1 МиБ = 1024 КиБ. */
@Serializable
enum class ByteUnits {
    @SerialName("decimal") DECIMAL,
    @SerialName("binary") BINARY,
}

@Serializable
enum class ThemeMode {
    @SerialName("system") SYSTEM,
    @SerialName("light") LIGHT,
    @SerialName("dark") DARK,
}

/** Same keys and values as the desktop's settings.json for what both have; the rest is Android's. */
@Serializable
data class UiSettings(
    val traffic: TrafficView = TrafficView.TOTAL,
    val units: ByteUnits = ByteUnits.DECIMAL,
    /** The user's own DNS servers, primary first. Empty: each server uses the DNS from its key. */
    val dnsCustom: List<String> = emptyList(),
    /** Connect to the last used server as soon as the application starts. */
    val autoConnect: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Material You colours instead of the orange of the brand. */
    val dynamicColor: Boolean = false,
    /** How often a connected tunnel is probed end to end again, in seconds; 0 = only once, at connect. */
    val recheckSec: Int = 60,
    val lastTunnelId: String? = null,
    /** The tunnel was up and the person has not turned it off: if the system kills the process, the service brings it back. */
    val wantedUp: Boolean = false,
    /** «Маршрутизация»: what goes through the VPN and what around it (same shape as the desktop's). */
    val routing: RoutingSettings = ROUTING_DEFAULTS,
    /** Notices the person closed (their ids), so they do not come back; MA7's own that it stopped sending are dropped from here. */
    val dismissedNotices: List<String> = emptyList(),
    /** «Обновлять автоматически»: check for a new version by itself and download it ahead (on a network that costs nothing). */
    val autoUpdate: Boolean = true,
    /** Epoch ms of the last check the background made, so that it does not ask more often than it should. */
    val updateCheckedAt: Long = 0,
    /** The first run's «Добро пожаловать» was pressed: the logo on its own is shown once, then the greeting with the key field. */
    val welcomed: Boolean = false,
)

private val WITH_DEFAULTS = Json { encodeDefaults = true }

const val MAX_CUSTOM_DNS = 2
const val MAX_DISMISSED = 500
val RECHECK_PRESETS = listOf(0, 30, 60, 300)
const val RECHECK_MIN = 10
const val RECHECK_MAX = 3600

fun validRecheck(n: Int): Boolean = n == 0 || n in RECHECK_MIN..RECHECK_MAX

private val IPV4 = Regex("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")
private val IPV6_CHARS = Regex("^[0-9A-Fa-f:.]+$")

/** A plain IPv4 or IPv6 address: no port, prefix or zone. */
fun isIpAddress(value: String): Boolean {
    if (IPV4.matches(value)) return true
    if (':' !in value || !IPV6_CHARS.matches(value)) return false
    // A string with a colon and only these characters is parsed as a literal, never looked up.
    return try {
        InetAddress.getByName(value)
        true
    } catch (_: Exception) {
        false
    }
}

/** Keeps what is valid and puts a default where it is not: the file may come from anywhere. */
fun UiSettings.sanitized(): UiSettings = copy(
    dnsCustom = if (dnsCustom.all(::isIpAddress)) dnsCustom.distinct().take(MAX_CUSTOM_DNS) else emptyList(),
    recheckSec = if (validRecheck(recheckSec)) recheckSec else 60,
    dismissedNotices = dismissedNotices.filter { it.length <= 200 }.distinct().takeLast(MAX_DISMISSED),
    // The lists end up in the engine's matcher and in the system's routing: only text that parses, as typed.
    routing = sanitizeRouting(WITH_DEFAULTS.encodeToJsonElement(RoutingSettings.serializer(), routing)) ?: ROUTING_DEFAULTS,
)

/** DNS servers the tunnel should use: the user's own when given, otherwise the key's, so a connection never ends up without DNS. */
fun resolveDns(configDns: List<String>, settings: UiSettings): List<String> =
    settings.dnsCustom.filter(::isIpAddress).ifEmpty { configDns }
