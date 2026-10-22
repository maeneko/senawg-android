package org.maeneko.senawg.core.routing

import java.net.IDN
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.maeneko.senawg.core.settings.isIpAddress

/*
 * Routing rules in the form of Throne's «simple rules»: three lists of `prefix:value` lines, one list per action, and a
 * default for everything no line names. A port of the desktop's src/shared/routingRules.ts: the golden file pins the
 * answers, so the texts of the errors are the desktop's, word for word.
 */

@Serializable
enum class RouteAction {
    @SerialName("proxy") PROXY,
    @SerialName("direct") DIRECT,
    @SerialName("block") BLOCK,
}

@Serializable
enum class RuleKind {
    @SerialName("domain") DOMAIN,
    @SerialName("suffix") SUFFIX,
    @SerialName("keyword") KEYWORD,
    @SerialName("regex") REGEX,
    @SerialName("ip") IP,
    @SerialName("ruleset") RULESET,
    @SerialName("processName") PROCESS_NAME,
    @SerialName("processPath") PROCESS_PATH,
}

@Serializable
data class RoutingRule(val action: RouteAction, val kind: RuleKind, val value: String)

/** «Простой»: only sites. «Продвинутый» has two views: `lists` (three lists) and `rules` (rules in the user's own order). */
@Serializable
enum class RoutingMode {
    @SerialName("simple") SIMPLE,
    @SerialName("lists") LISTS,
    @SerialName("rules") RULES,
}

/** What «Простой» does with its sites: only they go through the VPN, everything but them does, or they are blocked. */
@Serializable
enum class SimpleKind {
    @SerialName("only") ONLY,
    @SerialName("except") EXCEPT,
    @SerialName("block") BLOCK,
}

@Serializable
data class SimpleRouting(
    val kind: SimpleKind = SimpleKind.EXCEPT,
    val sites: String = "",
    /** Android only: packages that stay out of the VPN («Кроме»), or the only ones that go through it («Только»); not used by «Блок». */
    val apps: List<String> = emptyList(),
)

/** The action the apps of «Простой» get; null for «Блок»: an application cannot be blocked here. */
fun simpleAppsAction(kind: SimpleKind): RouteAction? = when (kind) {
    SimpleKind.EXCEPT -> RouteAction.DIRECT
    SimpleKind.ONLY -> RouteAction.PROXY
    SimpleKind.BLOCK -> null
}

private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
fun validPackage(value: String) = value.length <= 255 && PACKAGE.matches(value)

const val MAX_SIMPLE_APPS = 200

/** One rule of the `rules` view: a name, an action and lines, as typed. */
@Serializable
data class AdvancedRule(val name: String, val action: RouteAction, val lines: String, val enabled: Boolean = true)

/** Where everything no line names goes. */
@Serializable
enum class Final {
    @SerialName("proxy") PROXY,
    @SerialName("direct") DIRECT,
}

/** What is stored: the lists as the user typed them, comments and all. */
@Serializable
data class RoutingSettings(
    val name: String = "Default",
    val mode: RoutingMode = RoutingMode.SIMPLE,
    val simple: SimpleRouting = SimpleRouting(),
    val `final`: Final = Final.PROXY,
    val direct: String = "",
    val proxy: String = "",
    val block: String = "",
    val rules: List<AdvancedRule> = emptyList(),
) {
    fun list(action: RouteAction): String = when (action) {
        RouteAction.PROXY -> proxy
        RouteAction.DIRECT -> direct
        RouteAction.BLOCK -> block
    }
}

/** What the engine gets: the default and the rules in the order they are matched. */
@Serializable
data class RoutingConfig(val `final`: Final, val rules: List<RoutingRule>)

val ROUTING_DEFAULTS = RoutingSettings()

const val MAX_ROUTING_RULES = 2000
const val MAX_ROUTING_TEXT = 200_000
const val MAX_ROUTING_NAME = 64
const val MAX_ADVANCED_RULES = 100

private val KINDS = mapOf(
    "domain" to RuleKind.DOMAIN,
    "suffix" to RuleKind.SUFFIX,
    "keyword" to RuleKind.KEYWORD,
    "regex" to RuleKind.REGEX,
    "ip" to RuleKind.IP,
    "ruleset" to RuleKind.RULESET,
    "processname" to RuleKind.PROCESS_NAME,
    "processpath" to RuleKind.PROCESS_PATH,
)

val RULE_PREFIXES = listOf("domain", "suffix", "keyword", "regex", "ip", "ruleset", "processName", "processPath")

data class LineIssue(val line: Int, val text: String, val message: String)

private val CONTROL = Regex("[\\u0000-\\u001f\\u007f]")
private val KEYWORD = Regex("^[a-z0-9._-]{2,63}$")
private val RULESET = Regex("^(?:(?:geoip|geosite)-[a-z0-9._-]{1,80}|https://\\S{1,500})$", RegexOption.IGNORE_CASE)
private val DOMAIN_CHARS = Regex("^[\\p{L}\\p{N}.-]+$")
private val DOMAIN_ASCII = Regex("^(?!-)[a-z0-9-]{1,63}(?<!-)(\\.(?!-)[a-z0-9-]{1,63}(?<!-))+$")

/**
 * A site as the DNS proxy matches it: lower case, punycode, no «*.» and no trailing dot; null when it is not a domain
 * name (an address, a path, a single label such as «com»). Subdomains are covered by the engine, so «example.com» and
 * «*.example.com» mean the same.
 */
fun normalizeDomain(value: String): String? {
    var d = value.trim().lowercase()
    if (d.startsWith("*.")) d = d.substring(2)
    if (d.endsWith(".")) d = d.dropLast(1)
    if (d.isEmpty() || !DOMAIN_CHARS.matches(d)) return null
    val host = try {
        IDN.toASCII(d, IDN.ALLOW_UNASSIGNED).lowercase()
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (host.length > 253 || !DOMAIN_ASCII.matches(host)) return null
    // «1.2.3.4» is an address, not a site: the proxy never sees those.
    if (host.substringAfterLast('.').all { it in '0'..'9' }) return null
    return host
}

const val MIN_CIDR_V4 = 8
const val MIN_CIDR_V6 = 16

sealed interface NetParse {
    data class Ok(val value: String) : NetParse
    data class Err(val error: String) : NetParse
}

/** An address or a network in CIDR form, as it should be sent (IPv6 in lower case), or a reason. A bare address is one host. */
fun parseIpOrCidr(value: String): NetParse {
    val text = value.trim()
    val slash = text.indexOf('/')
    val addr = if (slash < 0) text else text.substring(0, slash)
    if (!isIpAddress(addr)) return NetParse.Err("Не похоже на IP-адрес или сеть вида 10.0.0.0/8")
    val v6 = ':' in addr
    val shown = if (v6) addr.lowercase() else addr
    if (slash < 0) return NetParse.Ok(shown)
    val bitsText = text.substring(slash + 1)
    if (!Regex("^\\d{1,3}$").matches(bitsText)) return NetParse.Err("Длина сети — число после «/»")
    val bits = bitsText.toInt()
    val max = if (v6) 128 else 32
    if (bits > max) return NetParse.Err("Длина сети не больше $max")
    val min = if (v6) MIN_CIDR_V6 else MIN_CIDR_V4
    if (bits < min) return NetParse.Err("Сеть слишком широкая: длина не меньше $min")
    return NetParse.Ok("$shown/$bits")
}

private sealed interface Parsed {
    data class Ok(val kind: RuleKind, val value: String) : Parsed
    data class Err(val message: String) : Parsed
}

private fun parseValue(kind: RuleKind, value: String): Parsed = when (kind) {
    RuleKind.DOMAIN, RuleKind.SUFFIX ->
        normalizeDomain(value)?.let { Parsed.Ok(kind, it) }
            ?: Parsed.Err("Не похоже на доменное имя (нужно хотя бы две части, например example.com)")
    RuleKind.KEYWORD -> {
        val k = value.lowercase()
        if (KEYWORD.matches(k)) Parsed.Ok(kind, k)
        else Parsed.Err("Ключевое слово: 2–63 символа из a–z, 0–9, точки, дефиса и подчёркивания")
    }
    RuleKind.REGEX -> when {
        value.isEmpty() || value.length > 256 || CONTROL.containsMatchIn(value) -> Parsed.Err("Регулярное выражение: до 256 символов")
        // The engine uses RE2: no lookaround, no back-references.
        Regex("\\(\\?(?:=|!|<=|<!)").containsMatchIn(value) || Regex("\\\\[1-9]").containsMatchIn(value) ->
            Parsed.Err("Регулярное выражение без просмотра вперёд/назад и обратных ссылок (движок RE2)")
        else -> try {
            Regex(value)
            Parsed.Ok(kind, value)
        } catch (_: Exception) {
            Parsed.Err("Некорректное регулярное выражение")
        }
    }
    RuleKind.IP -> when (val r = parseIpOrCidr(value)) {
        is NetParse.Ok -> Parsed.Ok(kind, r.value)
        is NetParse.Err -> Parsed.Err(r.error)
    }
    RuleKind.RULESET ->
        if (RULESET.matches(value)) Parsed.Ok(kind, if (value.startsWith("https")) value else value.lowercase())
        else Parsed.Err("Набор: geoip-ru, geosite-ru или ссылка https://…")
    RuleKind.PROCESS_NAME ->
        if (value.isEmpty() || value.length > 255 || CONTROL.containsMatchIn(value) || '\\' in value || '/' in value)
            Parsed.Err("Имя процесса — имя исполняемого файла без пути (spotify, Telegram)")
        else Parsed.Ok(kind, value)
    RuleKind.PROCESS_PATH ->
        if (!Regex("^(?:/|[A-Za-z]:\\\\)").containsMatchIn(value) || value.length > 4096 || CONTROL.containsMatchIn(value))
            Parsed.Err("Путь к программе — полный, например /usr/bin/spotify")
        else Parsed.Ok(kind, value)
}

data class LineResult(val rule: Pair<RuleKind, String>?, val error: String? = null)

/** One line: a rule, or nothing (blank, comment), or why it is refused. */
fun parseRoutingLine(raw: String): LineResult {
    val line = raw.trim()
    if (line.isEmpty() || line.startsWith("#")) return LineResult(null)
    val colon = line.indexOf(':')
    val prefix = if (colon > 0) line.substring(0, colon).trim().lowercase() else ""
    var kind = KINDS[prefix]
    var value = if (kind != null) line.substring(colon + 1).trim() else line
    if (kind == null) {
        if (colon > 0) {
            // «2001:db8::/32» without «ip:» lands here too; say what is accepted rather than guess.
            return LineResult(null, "Неизвестный префикс «${line.substring(0, colon)}:». Допустимы: ${RULE_PREFIXES.joinToString(", ")}")
        }
        // No prefix: an address or a network is an `ip:` line, anything else a site and its subdomains.
        kind = if (Regex("^[\\d.]+(?:/\\d+)?$").matches(line)) RuleKind.IP else RuleKind.SUFFIX
        value = line
    }
    return when (val p = parseValue(kind, value)) {
        is Parsed.Ok -> LineResult(p.kind to p.value)
        is Parsed.Err -> LineResult(null, p.message)
    }
}

private val NEWLINE = Regex("\r?\n")

data class TextResult(val rules: List<RoutingRule>, val errors: List<LineIssue>)

fun parseRoutingText(text: String, action: RouteAction): TextResult {
    val rules = ArrayList<RoutingRule>()
    val errors = ArrayList<LineIssue>()
    val seen = HashSet<Pair<RuleKind, String>>()
    text.split(NEWLINE).forEachIndexed { i, raw ->
        val (rule, error) = parseRoutingLine(raw)
        if (error != null) errors += LineIssue(i + 1, raw.trim(), error)
        if (rule == null) return@forEachIndexed
        if (seen.add(rule)) rules += RoutingRule(action, rule.first, rule.second)
    }
    return TextResult(rules, errors)
}

/** «Простой»: what its kind sends where — the default, and the action the sites get. */
fun simpleKindOf(kind: SimpleKind): Pair<Final, RouteAction> = when (kind) {
    SimpleKind.ONLY -> Final.DIRECT to RouteAction.PROXY
    SimpleKind.EXCEPT -> Final.PROXY to RouteAction.DIRECT
    SimpleKind.BLOCK -> Final.PROXY to RouteAction.BLOCK
}

data class SitesResult(val sites: List<String>, val errors: List<LineIssue>)

private val SITE_SPLIT = Regex("[\\s,;]+")
private val SCHEME = Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)
private val LOOKS_PREFIXED = Regex("^[a-z]+:[^/]", RegexOption.IGNORE_CASE)

/**
 * The sites of «Простой»: a site per line, or several separated by commas or spaces. A link is fine (the site is taken
 * from it), a prefix is not: prefixes belong to «Продвинутый».
 */
fun parseSites(text: String): SitesResult {
    val sites = ArrayList<String>()
    val errors = ArrayList<LineIssue>()
    val seen = HashSet<String>()
    text.split(NEWLINE).forEachIndexed { i, raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
        for (token in line.split(SITE_SPLIT).filter { it.isNotEmpty() }) {
            // «https://user@www.example.com:8443/path?q» → «www.example.com»
            val host = token.replace(SCHEME, "").split('/', '?', '#')[0].replace(Regex("^.*@"), "").replace(Regex(":\\d+$"), "")
            val site = if (':' in host) null else normalizeDomain(host)
            if (site == null) {
                val prefixed = LOOKS_PREFIXED.containsMatchIn(token) && RULE_PREFIXES.any { token.lowercase().startsWith(it.lowercase() + ":") }
                errors += LineIssue(
                    i + 1, token,
                    if (prefixed) "В простом режиме только сайты; префиксы — в продвинутом"
                    else "Не похоже на сайт (нужно хотя бы две части, например example.com)",
                )
                continue
            }
            if (seen.add(site)) sites += site
        }
    }
    return SitesResult(sites, errors)
}

data class ParsedRouting(
    val `final`: Final,
    val rules: List<RoutingRule>,
    val siteErrors: List<LineIssue>,
    val errors: Map<RouteAction, List<LineIssue>>,
    val ruleErrors: List<List<LineIssue>>,
)

private val LISTS = listOf(RouteAction.PROXY, RouteAction.DIRECT, RouteAction.BLOCK)

/** The mode in force parsed, for the editor to show errors and the engine to get rules. */
fun parseRouting(settings: RoutingSettings): ParsedRouting {
    var final = settings.`final`
    val rules = ArrayList<RoutingRule>()
    var siteErrors: List<LineIssue> = emptyList()
    val errors = LISTS.associateWith { emptyList<LineIssue>() }.toMutableMap()
    val ruleErrors = MutableList(settings.rules.size) { emptyList<LineIssue>() }
    when (settings.mode) {
        RoutingMode.SIMPLE -> {
            val (f, action) = simpleKindOf(settings.simple.kind)
            val parsed = parseSites(settings.simple.sites)
            final = f
            siteErrors = parsed.errors
            parsed.sites.mapTo(rules) { RoutingRule(action, RuleKind.SUFFIX, it) }
            simpleAppsAction(settings.simple.kind)?.let { a -> settings.simple.apps.mapTo(rules) { RoutingRule(a, RuleKind.PROCESS_NAME, it) } }
        }
        RoutingMode.RULES -> settings.rules.forEachIndexed { i, r ->
            val parsed = parseRoutingText(r.lines, r.action)
            ruleErrors[i] = parsed.errors
            if (r.enabled) rules += parsed.rules
        }
        RoutingMode.LISTS -> for (action in LISTS) {
            val parsed = parseRoutingText(settings.list(action), action)
            errors[action] = parsed.errors
            rules += parsed.rules
        }
    }
    return ParsedRouting(final, rules, siteErrors, errors, ruleErrors)
}

private val LIST_NAMES = mapOf(RouteAction.PROXY to "Через VPN", RouteAction.DIRECT to "Напрямую", RouteAction.BLOCK to "Блокировать")

/** The `rules` view starts from the three lists, one rule each, so switching over loses nothing. */
fun rulesFromLists(settings: RoutingSettings): List<AdvancedRule> =
    LISTS.filter { settings.list(it).isNotBlank() }.map { AdvancedRule(LIST_NAMES.getValue(it), it, settings.list(it), true) }

/**
 * The first time «Продвинутый» is opened, the sites of «Простой» become `suffix:` lines in the list their kind names (and
 * the default that goes with it), so nothing typed is lost; lists that already have lines are left alone.
 */
fun listsFromSimple(settings: RoutingSettings): RoutingSettings? {
    if (listOf(settings.proxy, settings.direct, settings.block).any { it.isNotBlank() }) return null
    val (final, action) = simpleKindOf(settings.simple.kind)
    val sites = parseSites(settings.simple.sites).sites
    val apps = if (simpleAppsAction(settings.simple.kind) != null) settings.simple.apps else emptyList()
    if (sites.isEmpty() && apps.isEmpty()) return null
    val text = (sites.map { "suffix:$it" } + apps.map { "processName:$it" }).joinToString("\n")
    return settings.copy(
        `final` = final,
        proxy = if (action == RouteAction.PROXY) text else "",
        direct = if (action == RouteAction.DIRECT) text else "",
        block = if (action == RouteAction.BLOCK) text else "",
    )
}

/** The three lists as rules, all three (an empty one is a place to type), in the order the lists are matched. */
private fun listRules(settings: RoutingSettings): List<AdvancedRule> =
    LISTS.map { AdvancedRule(LIST_NAMES.getValue(it), it, settings.list(it), true) }

/**
 * The settings as the two lists, «Через VPN» and «В обход VPN» (and «Блокировать», when it has lines), are in force: «Простой» turned into
 * the lists it stands for, which is what the engine does with it anyway. The rules of «Продвинутый» are kept.
 */
fun asLists(settings: RoutingSettings): RoutingSettings =
    (if (settings.mode == RoutingMode.SIMPLE) listsFromSimple(settings) ?: settings else settings).copy(mode = RoutingMode.LISTS)

/**
 * The settings with «Продвинутый» in force: rules in order. Rules already set are kept; with none, the lists become the first three
 * rules, with the same answers, so nothing has to be typed again. The lists are kept; «Всё остальное» is the same for both.
 */
fun asAdvanced(settings: RoutingSettings): RoutingSettings {
    if (settings.mode == RoutingMode.RULES) return settings
    val lists = asLists(settings)
    return lists.copy(mode = RoutingMode.RULES, rules = settings.rules.ifEmpty { listRules(lists) })
}

/** What this platform can do with a rule; the rest is shown as a warning and not applied. */
data class RoutingCapabilities(
    /** processName: an application's package name (processPath has no meaning on Android). */
    val process: Boolean,
    /** ruleset: geoip-… / geosite-… */
    val ruleset: Boolean,
)

val NO_CAPABILITIES = RoutingCapabilities(process = false, ruleset = false)

data class Unsupported(val rule: RoutingRule, val reason: String)

fun unsupportedRules(rules: List<RoutingRule>, caps: RoutingCapabilities): List<Unsupported> = rules.mapNotNull { rule ->
    when {
        (rule.kind == RuleKind.PROCESS_NAME || rule.kind == RuleKind.PROCESS_PATH) && !caps.process ->
            Unsupported(rule, "правила по программам работают только в Linux")
        rule.kind == RuleKind.RULESET && !caps.ruleset -> Unsupported(rule, "наборы geoip/geosite пока не поддерживаются")
        else -> null
    }
}

/**
 * The routing the engine should apply, or null for «everything through the VPN» (no rules it can use). The lists in
 * settings were validated when they were saved; a line that no longer parses is skipped.
 */
fun resolveRouting(settings: RoutingSettings, caps: RoutingCapabilities = NO_CAPABILITIES): RoutingConfig? {
    val parsed = parseRouting(settings)
    val skip = unsupportedRules(parsed.rules, caps).map { it.rule }.toSet()
    val usable = parsed.rules.filter { it !in skip }
    return if (usable.isEmpty()) null else RoutingConfig(parsed.`final`, usable)
}

/** Rules that change nothing: every one sends its traffic where «Всё остальное» sends it anyway. Null when there is nothing to warn about. */
fun inertRouting(config: RoutingConfig?): Final? {
    if (config == null || config.rules.isEmpty()) return null
    val final = if (config.`final` == Final.PROXY) RouteAction.PROXY else RouteAction.DIRECT
    return if (config.rules.all { it.action == final }) config.`final` else null
}

/** The part of the settings that changes what the engine does; a change of it needs a new connection to show. */
fun routingKey(r: RoutingSettings): String {
    fun q(s: String) = Json.encodeToString(String.serializer(), s)
    val serial = { a: RouteAction -> a.name.lowercase() }
    return if (r.mode == RoutingMode.SIMPLE) {
        "[\"simple\",[\"${r.simple.kind.name.lowercase()}\",${q(r.simple.sites)}" + (if (r.simple.apps.isEmpty()) "" else ",[" + r.simple.apps.joinToString(",") { q(it) } + "]") + "]]"
    } else if (r.mode == RoutingMode.RULES) {
        "[\"rules\",[\"${r.`final`.name.lowercase()}\",[" +
            r.rules.joinToString(",") { "[\"${serial(it.action)}\",${q(it.lines)},${it.enabled}]" } + "]]]"
    } else {
        "[\"lists\",[\"${r.`final`.name.lowercase()}\",[${q(r.proxy)},${q(r.direct)},${q(r.block)}]]]"
    }
}

data class RoutingSummary(val text: String, val on: Boolean)

/** Text and flag for the chip on the main screen. */
fun routingSummary(settings: RoutingSettings, caps: RoutingCapabilities = NO_CAPABILITIES): RoutingSummary {
    val config = resolveRouting(settings, caps) ?: return RoutingSummary("Всё через VPN", false)
    inertRouting(config)?.let { return if (it == Final.PROXY) RoutingSummary("Всё через VPN", false) else RoutingSummary("Всё напрямую", true) }
    if (settings.mode == RoutingMode.SIMPLE) {
        val apps = config.rules.count { it.kind == RuleKind.PROCESS_NAME }
        val n = config.rules.size - apps
        if (n == 0) return RoutingSummary((if (settings.simple.kind == SimpleKind.ONLY) "Через VPN: " else "Напрямую: ") + plural(apps, "приложение", "приложения", "приложений"), true)
        val what = when (settings.simple.kind) {
            SimpleKind.ONLY -> "Только"
            SimpleKind.BLOCK -> "Блок"
            SimpleKind.EXCEPT -> "Кроме"
        }
        return RoutingSummary("$what ${plural(n, "сайт", "сайта", "сайтов")}" + if (apps > 0) ", ${plural(apps, "приложение", "приложения", "приложений")}" else "", true)
    }
    return RoutingSummary("${settings.name} · ${plural(config.rules.size, "правило", "правила", "правил")}", true)
}

/**
 * The chip's text on Android, where the lists are the main editor: what goes where, «Через VPN: 2 сайта, 8 приложений», rather than the
 * desktop's «Default · 10 правил». Rules in order keep the desktop's text, as does anything that changes nothing.
 */
fun routingChip(settings: RoutingSettings, caps: RoutingCapabilities = NO_CAPABILITIES): RoutingSummary {
    val desktop = routingSummary(settings, caps)
    if (settings.mode == RoutingMode.RULES || !desktop.on) return desktop
    val config = resolveRouting(asLists(settings), caps) ?: return desktop
    if (inertRouting(config) != null) return desktop
    val parts = listOf(RouteAction.PROXY to "Через VPN", RouteAction.DIRECT to "В обход VPN", RouteAction.BLOCK to "Блок").mapNotNull { (action, label) ->
        val rules = config.rules.filter { it.action == action }
        val apps = rules.count { it.kind == RuleKind.PROCESS_NAME }
        if (rules.isEmpty()) null else Triple(label, rules.size - apps, apps)
    }
    val text = parts.singleOrNull()?.let { (label, sites, apps) ->
        "$label: " + listOfNotNull(
            sites.takeIf { it > 0 }?.let { plural(it, "сайт", "сайта", "сайтов") },
            apps.takeIf { it > 0 }?.let { plural(it, "приложение", "приложения", "приложений") },
        ).joinToString(", ")
    } ?: parts.joinToString(" · ") { (label, sites, apps) -> "$label: ${sites + apps}" }
    return RoutingSummary(text, true)
}

private fun plural(n: Int, one: String, few: String, many: String): String {
    val mod100 = n % 100
    val mod10 = n % 10
    val word = if (mod100 in 11..14) many else if (mod10 == 1) one else if (mod10 in 2..4) few else many
    return "$n $word"
}

private fun cleanName(value: JsonElement?, fallback: String): String {
    val s = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return fallback
    return s.replace(CONTROL, " ").trim().take(MAX_ROUTING_NAME).ifEmpty { fallback }
}

private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun action(e: JsonElement?): RouteAction? = when (e.str()) {
    "proxy" -> RouteAction.PROXY
    "direct" -> RouteAction.DIRECT
    "block" -> RouteAction.BLOCK
    else -> null
}

/**
 * Keeps a routing object a file sent only if everything in it parses (every mode, not only the one in force: switching must
 * never land on text that was never checked); otherwise null.
 */
fun sanitizeRouting(input: JsonElement?): RoutingSettings? {
    val raw = input as? JsonObject ?: return null
    val final = when (raw["final"].str()) {
        "proxy" -> Final.PROXY
        "direct" -> Final.DIRECT
        else -> return null
    }
    val mode = when (raw["mode"].str()) {
        "lists" -> RoutingMode.LISTS
        "rules" -> RoutingMode.RULES
        else -> RoutingMode.SIMPLE
    }
    var simple = ROUTING_DEFAULTS.simple
    if (raw.containsKey("simple")) {
        val sm = raw["simple"] as? JsonObject ?: return null
        val kind = when (sm["kind"].str()) {
            "only" -> SimpleKind.ONLY
            "except" -> SimpleKind.EXCEPT
            "block" -> SimpleKind.BLOCK
            else -> return null
        }
        val sites = sm["sites"].str() ?: return null
        if (sites.length > MAX_ROUTING_TEXT) return null
        val parsed = parseSites(sites)
        if (parsed.errors.isNotEmpty() || parsed.sites.size > MAX_ROUTING_RULES) return null
        val apps = LinkedHashSet<String>()
        if (sm.containsKey("apps")) {
            val arr = sm["apps"] as? JsonArray ?: return null
            if (arr.size > MAX_SIMPLE_APPS) return null
            for (item in arr) {
                val pkg = item.str() ?: return null
                if (!validPackage(pkg)) return null
                apps += pkg
            }
        }
        simple = SimpleRouting(kind, sites, apps.toList())
    }
    val lists = HashMap<RouteAction, String>()
    var simpleTotal = 0
    for (a in LISTS) {
        val text = raw[a.name.lowercase()].str() ?: return null
        if (text.length > MAX_ROUTING_TEXT) return null
        val parsed = parseRoutingText(text, a)
        if (parsed.errors.isNotEmpty()) return null
        simpleTotal += parsed.rules.size
        lists[a] = text
    }
    if (simpleTotal > MAX_ROUTING_RULES) return null

    val rules = ArrayList<AdvancedRule>()
    var advancedTotal = 0
    if (raw.containsKey("rules")) {
        val arr = raw["rules"] as? JsonArray ?: return null
        if (arr.size > MAX_ADVANCED_RULES) return null
        for (item in arr) {
            val r = item as? JsonObject ?: return null
            val act = action(r["action"]) ?: return null
            val lines = r["lines"].str() ?: return null
            if (lines.length > MAX_ROUTING_TEXT) return null
            val parsed = parseRoutingText(lines, act)
            if (parsed.errors.isNotEmpty()) return null
            val enabled = r["enabled"]
            if (enabled != null && (enabled as? JsonPrimitive)?.booleanOrNull == null) return null
            advancedTotal += parsed.rules.size
            rules += AdvancedRule(cleanName(r["name"], "Правило ${rules.size + 1}"), act, lines, (enabled as? JsonPrimitive)?.booleanOrNull != false)
        }
    }
    if (advancedTotal > MAX_ROUTING_RULES) return null
    return RoutingSettings(
        cleanName(raw["name"], ROUTING_DEFAULTS.name), mode, simple, final,
        lists[RouteAction.DIRECT].orEmpty(), lists[RouteAction.PROXY].orEmpty(), lists[RouteAction.BLOCK].orEmpty(), rules,
    )
}
