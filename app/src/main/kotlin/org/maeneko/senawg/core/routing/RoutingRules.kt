package org.maeneko.senawg.core.routing

import java.net.IDN
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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

/** A group of lines: the sites and, where the platform can match by program, the names of the programs. */
@Serializable
data class RoutingList(val sites: List<String> = emptyList(), val apps: List<String> = emptyList())

/** «Блокировать» works on sites only: the helper has no block-by-program group here. */
@Serializable
data class BlockRouting(val sites: List<String> = emptyList())

@Serializable
data class SimpleRouting(
    val kind: SimpleKind = SimpleKind.EXCEPT,
    val sites: List<String> = emptyList(),
    /** Android only: packages that stay out of the VPN («Кроме»), or the only ones that go through it («Только»); not used by «Блок». */
    val apps: List<String> = emptyList(),
) {
    /** The old shape kept the sites as one text; this keeps samples and older call sites short. */
    constructor(kind: SimpleKind, sites: String, apps: List<String> = emptyList()) : this(kind, routingLines(sites), apps)

    constructor(sites: String) : this(SimpleKind.EXCEPT, routingLines(sites))
}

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
data class AdvancedRule(val name: String, val action: RouteAction, val lines: List<String>, val enabled: Boolean = true) {
    /** The old shape kept the lines as one text; this keeps call sites that build a rule short. */
    constructor(name: String, action: RouteAction, lines: String, enabled: Boolean = true) :
        this(name, action, routingLines(lines), enabled)
}

/** One rule's lines as the editor's text field shows them. */
fun AdvancedRule.text(): String = lines.joinToString("\n")

/** The rule with its lines replaced by typed text; comments and order are kept, blank lines are not data. */
fun AdvancedRule.withText(text: String): AdvancedRule = copy(lines = routingLines(text))

/** Where everything no line names goes. */
@Serializable
enum class Final {
    @SerialName("proxy") PROXY,
    @SerialName("direct") DIRECT,
}

/**
 * What is stored: the groups with their arrays, as the person typed them, comments and all.
 *
 * The reader ([sanitizeRouting]) takes both this shape and the flat text before it; the writer
 * ([RoutingSettingsSerializer]) always writes this one.
 */
@Serializable(with = RoutingSettingsSerializer::class)
data class RoutingSettings(
    /**
     * The routing's own name: a label of the interface ([ROUTING_NAME]), the same for every file and not editable. A file
     * may carry another one — the desktop writes the name of the set — but [sanitizeRouting] ignores it.
     */
    val name: String = ROUTING_NAME,
    val mode: RoutingMode = RoutingMode.SIMPLE,
    val simple: SimpleRouting = SimpleRouting(),
    /** «Через VPN». */
    val through: RoutingList = RoutingList(),
    /** «В обход VPN». */
    val bypass: RoutingList = RoutingList(),
    val block: BlockRouting = BlockRouting(),
    val `final`: Final = Final.PROXY,
    val rules: List<AdvancedRule> = emptyList(),
) {
    /** A group's lines as stored: its sites, then its applications as `processName:` lines. */
    fun linesOf(action: RouteAction): List<String> = when (action) {
        RouteAction.PROXY -> through.sites + through.apps.map { "processName:$it" }
        RouteAction.DIRECT -> bypass.sites + bypass.apps.map { "processName:$it" }
        RouteAction.BLOCK -> block.sites
    }

    fun appsOf(action: RouteAction): List<String> = when (action) {
        RouteAction.PROXY -> through.apps
        RouteAction.DIRECT -> bypass.apps
        RouteAction.BLOCK -> emptyList()
    }

    /** A group as one text: what the editor's field shows and the engine's line parser reads. */
    fun textOf(action: RouteAction): String = linesOf(action).joinToString("\n")

    /** The old name of [textOf], kept for the editor and the tests that read a list. */
    fun list(action: RouteAction): String = textOf(action)

    /** The settings with a group's text taken apart again into sites and `processName:` applications. */
    fun withText(action: RouteAction, text: String): RoutingSettings = when (action) {
        RouteAction.PROXY -> copy(through = routingList(text))
        RouteAction.DIRECT -> copy(bypass = routingList(text))
        RouteAction.BLOCK -> copy(block = BlockRouting(routingLines(text)))
    }
}

/** What the engine gets: the default and the rules in the order they are matched. */
@Serializable
data class RoutingConfig(val `final`: Final, val rules: List<RoutingRule>)

/**
 * The routing's name as the interface knows it. It is not a rule and not a setting: the desktop keeps a routing's name
 * there, Android shows this one wherever a file's name would have been, and never lets it be typed.
 */
const val ROUTING_NAME = "По умолчанию"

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

/** Text as stored lines: trimmed, blanks dropped, comments kept (Android keeps the person's notes in the file). */
private fun routingLines(text: String): List<String> =
    text.split(NEWLINE).map { it.trim() }.filter { it.isNotEmpty() }

/** A group's text split into sites and `processName:` applications. */
private fun routingList(text: String): RoutingList {
    val (sites, apps) = takeApps(routingLines(text))
    return RoutingList(sites, apps)
}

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
            val parsed = parseSites(settings.simple.sites.joinToString("\n"))
            final = f
            siteErrors = parsed.errors
            parsed.sites.mapTo(rules) { RoutingRule(action, RuleKind.SUFFIX, it) }
            simpleAppsAction(settings.simple.kind)?.let { a -> settings.simple.apps.mapTo(rules) { RoutingRule(a, RuleKind.PROCESS_NAME, it) } }
        }
        RoutingMode.RULES -> settings.rules.forEachIndexed { i, r ->
            val parsed = parseRoutingText(r.text(), r.action)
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
    LISTS.filter { settings.linesOf(it).isNotEmpty() }.map { AdvancedRule(LIST_NAMES.getValue(it), it, settings.linesOf(it), true) }

/**
 * The first time «Продвинутый» is opened, the sites of «Простой» become `suffix:` lines in the list their kind names (and
 * the default that goes with it), so nothing typed is lost; lists that already have lines are left alone.
 */
fun listsFromSimple(settings: RoutingSettings): RoutingSettings? {
    if (LISTS.any { settings.linesOf(it).isNotEmpty() }) return null
    val (final, action) = simpleKindOf(settings.simple.kind)
    val sites = parseSites(settings.simple.sites.joinToString("\n")).sites
    val apps = if (simpleAppsAction(settings.simple.kind) != null) settings.simple.apps else emptyList()
    if (sites.isEmpty() && apps.isEmpty()) return null
    val lines = sites.map { "suffix:$it" } + apps.map { "processName:$it" }
    return when (action) {
        RouteAction.PROXY -> settings.copy(`final` = final, through = RoutingList(sites = lines))
        RouteAction.DIRECT -> settings.copy(`final` = final, bypass = RoutingList(sites = lines))
        RouteAction.BLOCK -> settings.copy(`final` = final, block = BlockRouting(sites = lines))
    }
}

/** The three lists as rules, all three (an empty one is a place to type), in the order the lists are matched. */
private fun listRules(settings: RoutingSettings): List<AdvancedRule> =
    LISTS.map { AdvancedRule(LIST_NAMES.getValue(it), it, settings.linesOf(it), true) }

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
fun routingKey(r: RoutingSettings): String = buildJsonArray {
    add(r.mode.name.lowercase())
    add(
        if (r.mode == RoutingMode.SIMPLE) buildJsonArray {
            add(r.simple.kind.name.lowercase())
            add(stringArray(r.simple.sites))
        } else if (r.mode == RoutingMode.RULES) buildJsonArray {
            add(r.`final`.name.lowercase())
            add(buildJsonArray {
                for (rule in r.rules) add(buildJsonArray {
                    add(rule.action.name.lowercase())
                    add(stringArray(rule.lines))
                    add(rule.enabled)
                })
            })
        } else buildJsonArray {
            add(r.`final`.name.lowercase())
            add(buildJsonArray {
                add(stringArray(r.through.sites))
                add(stringArray(r.through.apps))
                add(stringArray(r.bypass.sites))
                add(stringArray(r.bypass.apps))
                add(stringArray(r.block.sites))
            })
        },
    )
}.toString()

private fun stringArray(lines: List<String>): JsonArray = buildJsonArray { lines.forEach { add(it) } }

private fun linesLength(lines: List<String>): Int = lines.sumOf { it.length }

private fun groupLength(list: RoutingList): Int = linesLength(list.sites) + linesLength(list.apps)

private fun groupLength(lines: List<String>): Int = linesLength(lines)

/**
 * Android's routing key: the desktop's ([routingKey]) plus the packages of «Простой», which this platform really applies
 * («Кроме» keeps them out of the VPN, «Только» lets only them in). Both the tunnel and the stale marker use this one.
 */
fun androidRoutingKey(r: RoutingSettings): String {
    val base = routingKey(r)
    if (r.mode != RoutingMode.SIMPLE || r.simple.apps.isEmpty()) return base
    return buildJsonArray {
        add("simple")
        add(buildJsonArray {
            add(r.simple.kind.name.lowercase())
            add(stringArray(r.simple.sites))
            add(stringArray(r.simple.apps))
        })
    }.toString()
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
 *
 * Both shapes are taken: the nested one (`through`/`bypass`/`block` with arrays) and the flat one written before it
 * (`proxy`/`direct`/`block` as text, `simple.sites` as text, `rules[].lines` as text). The result is always the nested
 * shape, so an old settings.json is migrated as it is read. Comments stay in the arrays on Android: they are the person's
 * notes, and the code that parses lines ignores them.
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
        val sites = cleanSimpleSites(sm["sites"]) ?: return null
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

    // The nested shape has objects where the old one had text. A mix is not a shape this application ever wrote.
    val nested = raw["through"] is JsonObject || raw["bypass"] is JsonObject || raw["block"] is JsonObject
    val through: RoutingList
    val bypass: RoutingList
    val block: BlockRouting
    if (nested) {
        if (raw["through"] !is JsonObject || raw["bypass"] !is JsonObject || raw["block"] !is JsonObject) return null
        through = cleanRoutingList(raw["through"]) ?: return null
        bypass = cleanRoutingList(raw["bypass"]) ?: return null
        block = cleanBlock(raw["block"]) ?: return null
    } else {
        // The flat form: `proxy` and `direct` as text with `processName:` lines, `block` as text.
        through = cleanRoutingList(raw["proxy"]) ?: return null
        bypass = cleanRoutingList(raw["direct"]) ?: return null
        block = cleanBlock(raw["block"]) ?: return null
    }

    val listLinesCount =
        parseRoutingText(through.sites.joinToString("\n"), RouteAction.PROXY).rules.size +
            through.apps.size +
            parseRoutingText(bypass.sites.joinToString("\n"), RouteAction.DIRECT).rules.size +
            bypass.apps.size +
            parseRoutingText(block.sites.joinToString("\n"), RouteAction.BLOCK).rules.size
    if (listLinesCount > MAX_ROUTING_RULES) return null

    val rules = ArrayList<AdvancedRule>()
    var advancedLines = 0
    if (raw.containsKey("rules")) {
        val arr = raw["rules"] as? JsonArray ?: return null
        if (arr.size > MAX_ADVANCED_RULES) return null
        for (item in arr) {
            val r = item as? JsonObject ?: return null
            val act = action(r["action"]) ?: return null
            val rawLines = linesOf(r["lines"]) ?: return null
            val enabledElement = r["enabled"]
            if (enabledElement != null && (enabledElement as? JsonPrimitive)?.booleanOrNull == null) return null
            val lines = trimmedLines(rawLines)
            for (line in lines) if (parseRoutingLine(line).error != null) return null
            advancedLines += parseRoutingText(lines.joinToString("\n"), act).rules.size
            rules += AdvancedRule(
                cleanName(r["name"], "Правило ${rules.size + 1}"), act, lines,
                (enabledElement as? JsonPrimitive)?.booleanOrNull != false,
            )
        }
    }
    if (advancedLines > MAX_ROUTING_RULES) return null

    // The old shape was limited list by list (and rule by rule), not by one budget for everything: a file with
    // three large lists was accepted and must keep being accepted. The total stops a pathological pile of groups.
    val groupLengths = listOf(
        simple.sites.sumOf { it.length },
        groupLength(through),
        groupLength(bypass),
        groupLength(block.sites),
    )
    if (groupLengths.any { it > MAX_ROUTING_TEXT }) return null
    if (groupLengths.sum() > 4 * MAX_ROUTING_TEXT) return null
    val ruleLengths = rules.map { rule -> rule.lines.sumOf { it.length } }
    if (ruleLengths.any { it > MAX_ROUTING_TEXT }) return null
    if (ruleLengths.sum() > 4 * MAX_ROUTING_TEXT) return null

    return RoutingSettings(
        // The name is the interface's label, not a rule: whatever the file says is ignored here, so settings.json, a
        // bundle, «Файл…» and a saved set all land on the same name.
        ROUTING_NAME, mode, simple, through, bypass, block, final, rules,
    )
}

/** Text or an array of text, as lines; null when it is neither. */
private fun linesOf(value: JsonElement?): List<String>? {
    when (value) {
        null -> return null
        is JsonPrimitive -> return if (value.isString) value.content.split(NEWLINE) else null
        is JsonArray -> {
            val out = ArrayList<String>()
            for (item in value) {
                val p = item as? JsonPrimitive
                if (p == null || !p.isString) return null
                out += p.content.split(NEWLINE)
            }
            return out
        }
        else -> return null
    }
}

/** Lines as saved: trimmed, blanks dropped, whole-line comments kept (Android keeps the notes). */
private fun trimmedLines(lines: List<String>): List<String> =
    lines.map { it.trim() }.filter { it.isNotEmpty() }

private val PROCESS_LINE = Regex("^processname\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE)

/** A group's lines split into sites and programs; the programs go without their `processName:` prefix. */
private fun takeApps(lines: List<String>): Pair<List<String>, List<String>> {
    val sites = ArrayList<String>()
    val apps = LinkedHashSet<String>()
    for (line in lines) {
        val app = PROCESS_LINE.matchEntire(line)
        if (app != null) apps += app.groupValues[1].trim() else sites += line
    }
    return sites to apps.toList()
}

/** Sites and program names checked; null when any of them is refused. */
private fun cleanList(sites: List<String>, apps: List<String>): RoutingList? {
    for (site in sites) if (parseRoutingLine(site).error != null) return null
    for (app in apps) if (parseValue(RuleKind.PROCESS_NAME, app) !is Parsed.Ok) return null
    return RoutingList(sites, apps.distinct())
}

/** A group of the new form (or an old list's text): sites and programs. */
private fun cleanRoutingList(value: JsonElement?): RoutingList? {
    val primitive = value as? JsonPrimitive
    if (primitive != null) {
        if (!primitive.isString) return null
        val (sites, apps) = takeApps(trimmedLines(primitive.content.split(NEWLINE)))
        return cleanList(sites, apps)
    }
    val obj = value as? JsonObject ?: return null
    val rawSites = linesOf(obj["sites"]) ?: return null
    val rawApps = if (obj.containsKey("apps")) linesOf(obj["apps"]) ?: return null else emptyList()
    if (rawApps.any { it.trim().isEmpty() }) return null
    val (sites, apps) = takeApps(trimmedLines(rawSites))
    val programs = LinkedHashSet(apps)
    for (app in rawApps) programs += app.trim()
    return cleanList(sites, programs.toList())
}

/** «Блокировать»: sites only, which the helper can match; a `processName:` here stays a site if it parses. */
private fun cleanBlock(value: JsonElement?): BlockRouting? {
    val lines = when (value) {
        null -> return null
        is JsonPrimitive -> {
            if (!value.isString) return null
            trimmedLines(value.content.split(NEWLINE))
        }
        is JsonObject -> trimmedLines(linesOf(value["sites"]) ?: return null)
        else -> return null
    }
    for (line in lines) if (parseRoutingLine(line).error != null) return null
    return BlockRouting(lines)
}

/** The simple mode's sites: text or an array, a site per line (or several separated by commas), comments kept. */
private fun cleanSimpleSites(value: JsonElement?): List<String>? {
    val lines = trimmedLines(linesOf(value) ?: return null)
    val parsed = parseSites(lines.joinToString("\n"))
    if (parsed.errors.isNotEmpty() || parsed.sites.size > MAX_ROUTING_RULES) return null
    return lines
}

private fun listJson(list: RoutingList): JsonObject = buildJsonObject {
    put("sites", stringArray(list.sites))
    put("apps", stringArray(list.apps))
}

/** What the file gets: the nested shape the desktop writes, and nothing else. */
private fun routingJson(value: RoutingSettings): JsonObject = buildJsonObject {
    put("name", value.name)
    put("mode", when (value.mode) {
        RoutingMode.SIMPLE -> "simple"
        RoutingMode.LISTS -> "lists"
        RoutingMode.RULES -> "rules"
    })
    put("simple", buildJsonObject {
        put("kind", when (value.simple.kind) {
            SimpleKind.ONLY -> "only"
            SimpleKind.EXCEPT -> "except"
            SimpleKind.BLOCK -> "block"
        })
        put("sites", stringArray(value.simple.sites))
        // Android only: the desktop ignores the key, so it survives a round trip through it as an unknown one.
        if (value.simple.apps.isNotEmpty()) put("apps", stringArray(value.simple.apps))
    })
    put("through", listJson(value.through))
    put("bypass", listJson(value.bypass))
    put("block", buildJsonObject { put("sites", stringArray(value.block.sites)) })
    put("final", if (value.`final` == Final.PROXY) "proxy" else "direct")
    put("rules", buildJsonArray {
        for (rule in value.rules) add(buildJsonObject {
            put("name", rule.name)
            put("action", when (rule.action) {
                RouteAction.PROXY -> "proxy"
                RouteAction.DIRECT -> "direct"
                RouteAction.BLOCK -> "block"
            })
            put("lines", stringArray(rule.lines))
            put("enabled", rule.enabled)
        })
    })
    // The nested shape is the only one written: 0.9.2 cannot read either the arrays or the block object, and the flat
    // copy in `proxy`/`direct`/`blockText` would not change that. `settings.v1.bak` is the way back.
}

/**
 * The stored routing: reads both shapes (through [sanitizeRouting], all or nothing) and always writes the nested one.
 * The JSON-only cast is fine: everything here is stored with [appJson]-style encoders.
 */
object RoutingSettingsSerializer : KSerializer<RoutingSettings> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("org.maeneko.senawg.core.routing.RoutingSettings") {
        element<String>("name")
        element<String>("mode")
        element<String>("simple")
        element<String>("through")
        element<String>("bypass")
        element<String>("block")
        element<String>("final")
        element<String>("rules")
    }

    override fun serialize(encoder: Encoder, value: RoutingSettings) {
        val json = encoder as? JsonEncoder ?: throw SerializationException("RoutingSettings is stored as JSON only")
        json.encodeJsonElement(routingJson(value))
    }

    override fun deserialize(decoder: Decoder): RoutingSettings {
        val json = decoder as? JsonDecoder ?: throw SerializationException("RoutingSettings is stored as JSON only")
        return sanitizeRouting(json.decodeJsonElement()) ?: throw SerializationException("Не читаются правила маршрутизации")
    }
}
