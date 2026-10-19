package org.maeneko.senawg.core.routing

import kotlinx.serialization.Serializable

/** What the system is told about applications: the ones that stay out of the VPN, or the only ones that go through it. */
sealed interface AppRouting {
    data object None : AppRouting
    data class Disallow(val packages: Set<String>) : AppRouting
    data class Allow(val packages: Set<String>) : AppRouting
}

/**
 * The user's rules as this device carries them out. Applications are sorted by the system (a VPN either has an application
 * or not); names and addresses by the engine, which answers the DNS questions and builds the interface's routes.
 * [engine] is null when the interface can simply route everything into the tunnel. [warnings] are the rules that do nothing here.
 */
data class RoutingPlan(val apps: AppRouting, val engine: RoutingConfig?, val warnings: List<String>)

val ANDROID_CAPABILITIES = RoutingCapabilities(process = true, ruleset = false)

private val NAME_KINDS = setOf(RuleKind.DOMAIN, RuleKind.SUFFIX, RuleKind.KEYWORD, RuleKind.REGEX, RuleKind.IP)

fun planRouting(settings: RoutingSettings, self: String): RoutingPlan {
    val parsed = parseRouting(settings)
    val warnings = ArrayList<String>()
    for (u in unsupportedRules(parsed.rules, ANDROID_CAPABILITIES)) warnings += "«${u.rule.kind.prefix()}:${u.rule.value}»: ${u.reason}"
    val config = resolveRouting(settings, ANDROID_CAPABILITIES) ?: return RoutingPlan(AppRouting.None, null, warnings)

    val appRules = ArrayList<RoutingRule>()
    val other = ArrayList<RoutingRule>()
    for (r in config.rules) when (r.kind) {
        RuleKind.PROCESS_NAME -> appRules += r
        RuleKind.PROCESS_PATH -> warnings += "«processPath:${r.value}»: на Android программа задаётся именем пакета (processName:)"
        in NAME_KINDS -> other += r
        else -> {}
    }
    // The first rule that names an application decides for it, as in the desktop's.
    val byApp = LinkedHashMap<String, RouteAction>()
    for (r in appRules) byApp.putIfAbsent(r.value, r.action)
    byApp.remove(self)
    for ((pkg, action) in byApp) if (action == RouteAction.BLOCK) warnings += "«$pkg»: блокировка приложения недоступна на Android; выберите «Напрямую»"
    val direct = byApp.filterValues { it == RouteAction.DIRECT }.keys
    val proxy = byApp.filterValues { it == RouteAction.PROXY }.keys

    return if (config.`final` == Final.PROXY) {
        RoutingPlan(
            if (direct.isNotEmpty()) AppRouting.Disallow(direct) else AppRouting.None,
            if (other.isNotEmpty()) RoutingConfig(Final.PROXY, other) else null,
            warnings,
        )
    } else if (proxy.isNotEmpty()) {
        // Only these applications go in; the system cannot also route by site for the others.
        if (other.isNotEmpty()) warnings += "Правила по сайтам и сетям не действуют вместе с правилами по приложениям при «Всё остальное: Напрямую»: через VPN идут только выбранные приложения"
        RoutingPlan(AppRouting.Allow(proxy), null, warnings)
    } else {
        // «Everything direct» is also a routing: the interface carries only what the rules name.
        RoutingPlan(AppRouting.None, RoutingConfig(Final.DIRECT, other), warnings)
    }
}

private fun RuleKind.prefix(): String = when (this) {
    RuleKind.PROCESS_NAME -> "processName"
    RuleKind.PROCESS_PATH -> "processPath"
    else -> name.lowercase()
}

/** What the engine is started with (engine/mobile/routing.go: RoutingOptions). */
@Serializable
data class EngineOptions(
    val `final`: String,
    val rules: List<EngineRule>,
    val dnsAddr: String,
    val tunnelDns: List<String>,
    val directDns: List<String>,
    val tunnelV6: Boolean,
    val endpoint: String,
    val maxRoutes: Int,
    val settleMs: Int = -1,
)

@Serializable
data class EngineRule(val action: String, val kind: String, val value: String)

/** The address the system's resolver is pointed at while names are routed: it exists nowhere, the engine answers for it. */
const val VIRTUAL_DNS = "10.111.222.53"

fun engineOptions(
    config: RoutingConfig, tunnelDns: List<String>, directDns: List<String>, tunnelV6: Boolean, endpoint: String, nativeExclude: Boolean, settleMs: Int = -1,
) = EngineOptions(
    `final` = if (config.`final` == Final.PROXY) "proxy" else "direct",
    rules = config.rules.map { EngineRule(it.action.name.lowercase(), it.kind.name.lowercase(), it.value) },
    dnsAddr = VIRTUAL_DNS,
    tunnelDns = tunnelDns,
    directDns = directDns,
    tunnelV6 = tunnelV6,
    endpoint = endpoint,
    // Every address routed by name is one more route; without excludeRoute each costs dozens.
    maxRoutes = if (nativeExclude) 1500 else 128,
    settleMs = settleMs,
)
