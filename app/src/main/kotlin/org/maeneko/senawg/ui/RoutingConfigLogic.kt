package org.maeneko.senawg.ui

import java.util.Locale
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.maeneko.senawg.core.format.formatDate
import org.maeneko.senawg.core.format.plural
import org.maeneko.senawg.core.routing.BlockRouting
import org.maeneko.senawg.core.routing.BundleRead
import org.maeneko.senawg.core.routing.ROUTING_BUNDLE_FORMAT
import org.maeneko.senawg.core.routing.MAX_ROUTING_RULES
import org.maeneko.senawg.core.routing.MAX_SIMPLE_APPS
import org.maeneko.senawg.core.routing.NetParse
import org.maeneko.senawg.core.routing.ROUTING_NAME
import org.maeneko.senawg.core.routing.RULE_PREFIXES
import org.maeneko.senawg.core.routing.RouteAction
import org.maeneko.senawg.core.routing.RuleKind
import org.maeneko.senawg.core.routing.RoutingCapabilities
import org.maeneko.senawg.core.routing.RoutingList
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.RoutingSummary
import org.maeneko.senawg.core.routing.readBundle
import org.maeneko.senawg.core.routing.SimpleKind
import org.maeneko.senawg.core.routing.SimpleRouting
import org.maeneko.senawg.core.routing.normalizeDomain
import org.maeneko.senawg.core.routing.parseIpOrCidr
import org.maeneko.senawg.core.routing.parseRoutingLine
import org.maeneko.senawg.core.routing.routingChip
import org.maeneko.senawg.core.routing.sanitizeRouting
import org.maeneko.senawg.data.MAX_PROFILE_NAME
import org.maeneko.senawg.data.RoutingProfile
import org.maeneko.senawg.data.RoutingProfilesStore
import org.maeneko.senawg.data.ROUTING_PRESETS
import org.maeneko.senawg.data.SettingsStore
import org.maeneko.senawg.data.appJson

/*
 * «Конфигурация» without the screens: what a name may be, how a typed entry turns into a line, what the JSON says and
 * what a file holds. All of it is plain functions, so the screen only draws and the answers are pinned by unit tests.
 */

/** «Набор: …» / «Настройки: …» — the settings a change of rules comes from. */
const val CHIP_SET_PREFIX = "Набор:"

/**
 * The chip's text: a set in force answers where the rules came from, everything else is the summary of the rules.
 * [activeSet] is the name from `settings.activeRoutingSet`; a name that only differs in case is the same set.
 */
fun chipSummary(settings: RoutingSettings, activeSet: String?, caps: RoutingCapabilities): RoutingSummary {
    val name = activeSet?.trim()?.takeIf { it.isNotEmpty() }
    if (name != null) return RoutingSummary("$CHIP_SET_PREFIX $name", true)
    return routingChip(settings, caps)
}

/** The chip's «Набор:» and its name, kept apart so a long name is cut and the prefix is not. */
fun splitChip(text: String): Pair<String, String?> {
    if (!text.startsWith("$CHIP_SET_PREFIX ")) return text to null
    return CHIP_SET_PREFIX to text.removePrefix("$CHIP_SET_PREFIX ")
}

// ---------------------------------------------------------------- «По умолчанию»

/** «По умолчанию» is in force exactly when no set is named: the rules in force are their own, not a saved set's. */
fun defaultRowActive(activeSet: String?): Boolean = activeSet.isNullOrBlank()

private fun sameSetName(activeSet: String?, name: String): Boolean =
    activeSet != null && activeSet.trim().equals(name.trim(), ignoreCase = true)

/**
 * The short line under «По умолчанию»: what the rules in force hold, so the row does not look empty. Notes are not rules
 * and are not counted; ordered rules are counted as rules, not as the lists they were saved with.
 */
fun defaultRulesSummary(routing: RoutingSettings): String {
    if (routing.mode == RoutingMode.RULES) {
        val enabled = routing.rules.count { it.enabled }
        return if (enabled == 0) "правила не заданы" else plural(enabled, "правило", "правила", "правил")
    }
    val lists = listsOf(routing)
    fun sites(list: List<String>) = list.count { !it.trim().startsWith("#") }
    val sitesCount = sites(lists.through.sites) + sites(lists.bypass.sites) + sites(lists.block)
    val appsCount = lists.through.apps.size + lists.bypass.apps.size
    val parts = buildList {
        if (sitesCount > 0) add(plural(sitesCount, "сайт", "сайта", "сайтов"))
        if (appsCount > 0) add(plural(appsCount, "приложение", "приложения", "приложений"))
    }
    return if (parts.isEmpty()) "правила не заданы" else parts.joinToString(" · ")
}

/**
 * One line of «Наборы». [profile] is null for «По умолчанию»: the rules in force themselves, with nothing to edit and
 * nothing to delete; it is [active] while no set is named.
 */
data class RoutingRow(val name: String, val subtitle: String, val active: Boolean, val profile: RoutingProfile?)

/**
 * The list «Наборы» as the screen draws it: «По умолчанию» first and always — even with no sets saved — then the saved
 * sets in the store's own order. The default row is never [RoutingRow.profile].
 *
 * A set whose name matches one of [presets] is one that came with the application: nobody saved it, so its line says what
 * its rules hold rather than when it was saved. [presets] is a parameter so a test can name its own.
 */
fun routingRows(
    routing: RoutingSettings,
    activeSet: String?,
    profiles: List<RoutingProfile>,
    presets: Set<String> = ROUTING_PRESETS.map { it.name }.toSet(),
): List<RoutingRow> {
    val presetNames = presets.map { it.trim().lowercase() }.toSet()
    return buildList {
        add(RoutingRow(ROUTING_NAME, defaultRulesSummary(routing), defaultRowActive(activeSet), null))
        profiles.forEach { profile ->
            add(
                RoutingRow(
                    name = profile.name,
                    subtitle = if (profile.name.trim().lowercase() in presetNames) {
                        defaultRulesSummary(profile.routing)
                    } else {
                        "сохранён ${formatDate(profile.savedAt)}"
                    },
                    active = sameSetName(activeSet, profile.name),
                    profile = profile,
                ),
            )
        }
    }
}

/**
 * «По умолчанию» tapped: the set stops being named, the rules in force stay exactly as they are — the same rules, the
 * same tunnel, no reconnect. Nothing is written while the VPN is up (the rules are frozen) or when no set is named.
 *
 * @return true when the set was taken out of force.
 */
fun clearActiveRoutingSet(settings: SettingsStore, profiles: RoutingProfilesStore, locked: Boolean = false): Boolean {
    if (locked) return false
    if (settings.current().activeRoutingSet == null) return false
    settings.update { it.copy(activeRoutingSet = null) }
    if (profiles.active() != null) profiles.setActive(null)
    return true
}

/**
 * What «Конфигурация» says when `settings.json` holds routing this build could not read: the file is kept whole, the
 * lists show nothing, and the person has to know the rules are not lost. Null when there is nothing to say.
 */
fun rulesUnreadNotice(unread: Boolean): String? =
    if (!unread) null
    else "Правила из файла настроек не прочитаны и сохранены как есть. Они заменятся, когда вы сохраните новые."

/** Why the name cannot be saved, or null when it can. [editing] is the name of the set being changed, if any. */
fun profileNameProblem(name: String, editing: String?, names: List<String>): String? {
    val clean = name.trim()
    if (clean.isEmpty()) return "Введите имя набора"
    val key = clean.lowercase(Locale.ROOT)
    val self = editing?.trim()?.lowercase(Locale.ROOT)
    if (names.any { it.trim().lowercase(Locale.ROOT) == key } && key != self) return "Набор с таким именем уже есть"
    return null
}

// ---------------------------------------------------------------- a new set

/** The start of the name the export suggests: `senawg-routing-2026-11-27.json` says nothing about the rules. */
private const val IMPORT_NAME_PREFIX = "senawg-routing-"

/** The day the export puts in its name, taken out before what a person wrote beside it can be read. */
private val IMPORT_DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

/** What the strip leaves behind as seams: `senawg-routing-2026-11-27-дом.json` reads «дом», not «-дом». */
private const val IMPORT_SEAMS = " -_."

/** The name an imported file leaves in the field when nothing of its own is worth keeping. */
const val IMPORT_NAME = "Импорт"

/**
 * The name an imported file suggests for its set. The export writes `senawg-routing-2026-11-27.json`, so its prefix, the
 * day and the extension come off, the seams they leave are trimmed away, and what a person wrote beside them — «дом»,
 * «работа» — stays as the name. A plain export leaves nothing and reads as [IMPORT_NAME]. A name past the store's limit
 * is cut to it, so the import is never refused on save for a file name that was too long.
 */
fun importedSetName(fileName: String?): String {
    var name = fileName?.trim().orEmpty()
    if (name.endsWith(".json", ignoreCase = true)) name = name.dropLast(".json".length)
    if (name.startsWith(IMPORT_NAME_PREFIX, ignoreCase = true)) name = name.drop(IMPORT_NAME_PREFIX.length)
    name = name.replace(IMPORT_DATE, "").trim { it in IMPORT_SEAMS }
    return name.take(MAX_PROFILE_NAME).ifEmpty { IMPORT_NAME }
}

/**
 * The form an imported file opens: its rules laid out into the lists, the name the file suggests already in the field,
 * and nothing kept until «Сохранить». The set is new — there is nothing of it to replace — so a name another set holds
 * is refused by the form's own check instead of quietly overwriting it. The base is the imported routing itself: its
 * `final` and, for a set that lives by its ordered rules, its rules are what was imported and must be what is saved.
 *
 * The keyboard stays down: the name is given, and the lists are what the form was opened to look at.
 */
fun importedSetForm(routing: RoutingSettings, name: String): SetFormState {
    val lists = listsOf(routing)
    return SetFormState(null, name, lists.through, lists.bypass, lists.block, routing).apply { focusedOnce = true }
}

/** The three lists a form shows, whatever mode the set was saved in. */
data class FormLists(val through: RoutingList, val bypass: RoutingList, val block: List<String>)

/** A set as editable lists: `simple` is laid out by the action its kind names, `rules` keeps the lists it has. */
fun listsOf(routing: RoutingSettings): FormLists = when (routing.mode) {
    RoutingMode.SIMPLE -> when (routing.simple.kind) {
        SimpleKind.ONLY -> FormLists(RoutingList(routing.simple.sites, routing.simple.apps), RoutingList(), emptyList())
        SimpleKind.EXCEPT -> FormLists(RoutingList(), RoutingList(routing.simple.sites, routing.simple.apps), emptyList())
        SimpleKind.BLOCK -> FormLists(RoutingList(), RoutingList(), routing.simple.sites)
    }
    else -> FormLists(routing.through, routing.bypass, routing.block.sites)
}

/**
 * The routing a set is saved with. A set that lives by its ordered rules keeps them while its lists stay untouched: an
 * empty form must not turn them into three empty lists. Any list typed into puts the lists in force.
 *
 * [name] is the set's name, and it is not written into the routing: that lives in the store (`RoutingProfilesStore`),
 * the routing keeps its own fixed label. The parameter stays for the callers that carry both.
 */
@Suppress("UNUSED_PARAMETER")
fun routingOfForm(
    base: RoutingSettings,
    name: String,
    through: RoutingList,
    bypass: RoutingList,
    block: List<String>,
): RoutingSettings {
    val empty = through.sites.isEmpty() && through.apps.isEmpty() &&
        bypass.sites.isEmpty() && bypass.apps.isEmpty() && block.isEmpty()
    if (base.mode == RoutingMode.RULES && empty) return base
    return base.copy(
        mode = RoutingMode.LISTS,
        through = through,
        bypass = bypass,
        block = BlockRouting(block),
        // The simple sites were laid out into the lists above: keeping them would count them twice.
        simple = if (base.mode == RoutingMode.SIMPLE) SimpleRouting(SimpleKind.EXCEPT, emptyList()) else base.simple,
    )
}

private fun isNote(value: String) = value.trim().startsWith("#")

/** What a list's header says: «2 сайта, 1 приложение», «1 заметка», «0». Notes are not rules and are counted apart. */
fun listCountText(sites: List<String>, apps: List<String>): String {
    val real = sites.count { !isNote(it) }
    val notes = sites.size - real
    val parts = buildList {
        if (real > 0) add(plural(real, "сайт", "сайта", "сайтов"))
        if (apps.isNotEmpty()) add(plural(apps.size, "приложение", "приложения", "приложений"))
    }
    if (parts.isEmpty()) return if (notes > 0) plural(notes, "заметка", "заметки", "заметок") else "0"
    return parts.joinToString(", ")
}

/** A typed entry, ready for one of the lists. */
sealed interface Entry {
    data object Empty : Entry
    data class Site(val value: String) : Entry
    data class App(val value: String) : Entry
    data class Err(val message: String) : Entry
}

private val IP_LIKE = Regex("^[\\d.:]+(?:/\\d+)?$")
private const val SITE_ERROR = "Не похоже на сайт: нужно хотя бы две части, например example.com"
private const val APP_ON_ANDROID = "На Android приложение задаётся именем пакета, например org.telegram.messenger"

/**
 * What the add field makes of its text: a site (a note counts as one, it lives in the same array), an application, or
 * why neither. «Через VPN» and «В обход VPN» take `processName:` lines as applications; «Блокировать» has none.
 */
fun parseEntry(raw: String, action: RouteAction): Entry {
    val text = raw.trim()
    if (text.isEmpty()) return Entry.Empty
    if (text.startsWith("#")) return Entry.Site(text)
    val colon = text.indexOf(':')
    val prefixed = colon > 0 && RULE_PREFIXES.any { text.startsWith("$it:", ignoreCase = true) }
    if (!prefixed) {
        if (IP_LIKE.matches(text)) {
            return when (val ip = parseIpOrCidr(text)) {
                is NetParse.Ok -> Entry.Site(text)
                is NetParse.Err -> Entry.Err(ip.error)
            }
        }
        val site = normalizeDomain(text) ?: return Entry.Err(SITE_ERROR)
        return Entry.Site(site)
    }
    val parsed = parseRoutingLine(text)
    val rule = parsed.rule ?: return Entry.Err(parsed.error ?: SITE_ERROR)
    return when (rule.first) {
        RuleKind.PROCESS_NAME ->
            if (action == RouteAction.BLOCK) Entry.Err("Приложения здесь не блокируются") else Entry.App(rule.second)
        RuleKind.PROCESS_PATH -> Entry.Err(APP_ON_ANDROID)
        // The prefix is the person's: it is what the engine reads, so it stays as typed.
        else -> Entry.Site(text)
    }
}

/** How many rules the three lists hold together (notes are not rules). */
fun rulesInLists(through: RoutingList, bypass: RoutingList, block: List<String>): Int {
    fun real(sites: List<String>) = sites.count { !isNote(it) }
    return real(through.sites) + through.apps.size + real(bypass.sites) + bypass.apps.size + real(block)
}

/** Validation of one add field against its own list and the room left: why it cannot be added, or null. */
fun entryProblem(entry: Entry, action: RouteAction, sites: List<String>, apps: List<String>, through: RoutingList, bypass: RoutingList, block: List<String>): String? {
    when (entry) {
        is Entry.Err -> return entry.message
        Entry.Empty -> return null
        is Entry.Site -> {
            if (sites.any { it.trim().equals(entry.value, ignoreCase = true) }) return "Уже есть в этом списке"
            if (rulesInLists(through, bypass, block) >= MAX_ROUTING_RULES) return "Список заполнен: не больше $MAX_ROUTING_RULES"
        }
        is Entry.App -> {
            if (action == RouteAction.BLOCK) return "Приложения здесь не блокируются"
            if (apps.any { it == entry.value }) return "Уже есть в этом списке"
            if (apps.size >= MAX_SIMPLE_APPS) return "Список заполнен: не больше $MAX_SIMPLE_APPS"
            if (rulesInLists(through, bypass, block) >= MAX_ROUTING_RULES) return "Список заполнен: не больше $MAX_ROUTING_RULES"
        }
    }
    return null
}

/** The list a value already stands in before [action], and its name: a repeat there is a warning, not a refusal. */
fun otherListWith(value: String, action: RouteAction, through: RoutingList, bypass: RoutingList, block: List<String>): String? {
    fun has(sites: List<String>) = sites.any { it.trim().equals(value.trim(), ignoreCase = true) }
    return when (action) {
        RouteAction.PROXY -> null
        RouteAction.DIRECT -> if (has(through.sites)) "Через VPN" else null
        RouteAction.BLOCK -> when {
            has(through.sites) -> "Через VPN"
            has(bypass.sites) -> "В обход VPN"
            else -> null
        }
    }
}

// ---------------------------------------------------------------- JSON

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
private val PRETTY = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/**
 * The routing as «Продвинутый» edits it: the stored shape, indented, without `name`. The name is the interface's label
 * ([org.maeneko.senawg.core.routing.ROUTING_NAME]) and has no field to edit; a text that carries one is still read, the
 * name in it is ignored, so the same text round-trips without ever showing it.
 */
fun routingJsonText(routing: RoutingSettings): String {
    val stored = PRETTY.encodeToJsonElement(RoutingSettings.serializer(), routing).jsonObject
    return PRETTY.encodeToString(JsonObject.serializer(), JsonObject(stored - "name"))
}

sealed interface JsonResult {
    data class Ok(val routing: RoutingSettings) : JsonResult
    data class Err(val message: String, val line: Int? = null, val column: Int? = null) : JsonResult
}

private val OFFSET = Regex("offset (\\d+)")
private val LINE_COLUMN = Regex("line (\\d+), column (\\d+)")

/** «строка, символ» of an offset: 1-based, the column counted from the line's start. */
fun placeOf(text: String, offset: Int): Pair<Int, Int> {
    val at = offset.coerceIn(0, text.length)
    val before = text.take(at)
    val line = before.count { it == '\n' } + 1
    val column = at - (before.lastIndexOf('\n') + 1) + 1
    return line to column
}

/** The place a parser's message names, when it names one. */
private fun placeFromMessage(text: String, message: String): Pair<Int?, Int?>? {
    OFFSET.find(message)?.groupValues?.get(1)?.toIntOrNull()?.let { return placeOf(text, it) }
    LINE_COLUMN.find(message)?.let { m ->
        val line = m.groupValues[1].toIntOrNull() ?: return null
        val column = m.groupValues[2].toIntOrNull() ?: return null
        return line to column
    }
    return null
}

/** The selection that marks a line whole: from its first character to its last. */
fun lineSelection(text: String, line: Int): IntRange {
    if (line <= 0) return 0..0
    var start = 0
    var current = 1
    while (current < line) {
        val next = text.indexOf('\n', start)
        if (next < 0) return text.length..text.length
        start = next + 1
        current++
    }
    val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
    return start until end
}

/** The editor's text taken apart: the object, then the routing in it. */
fun parseRoutingJson(text: String): JsonResult {
    val element = try {
        appJson.parseToJsonElement(text)
    } catch (e: SerializationException) {
        val message = e.message.orEmpty()
        val place = placeFromMessage(text, message)
        return JsonResult.Err("Не удалось разобрать JSON — проверьте запятые и кавычки", place?.first, place?.second)
    } catch (_: Exception) {
        return JsonResult.Err("Не удалось разобрать JSON — проверьте запятые и кавычки")
    }
    if (element !is JsonObject) return JsonResult.Err("Правила маршрутизации — объект JSON")
    val routing = sanitizeRouting(element)
        ?: return JsonResult.Err("Не похоже на правила: проверьте final, mode и списки")
    return JsonResult.Ok(routing)
}

// ---------------------------------------------------------------- files

/** The desktop's limit; a routing file is a few kilobytes, a big one is a mistake. */
const val ROUTING_FILE_MAX = 1024 * 1024

sealed interface FileResult {
    data class Ok(val routing: RoutingSettings, val name: String?) : FileResult
    data class Err(val message: String) : FileResult
}

private fun strings(value: JsonElement?): List<String>? = when (value) {
    is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    is JsonPrimitive -> if (value.isString) value.content.split("\n") else null
    else -> null
}

/** The first line a file would refuse, named as the lists are: it is the one a person has to fix first. */
fun firstBadLine(input: JsonObject): String? {
    val groups = listOf("Через VPN" to "through", "В обход VPN" to "bypass", "Блокировать" to "block")
    for ((label, key) in groups) {
        val group = input[key] as? JsonObject ?: continue
        val sites = strings(group["sites"]) ?: continue
        sites.forEachIndexed { i, line ->
            val error = parseRoutingLine(line).error
            if (error != null) return "Строка ${i + 1} в «$label»: $error"
        }
    }
    return null
}

/** The sentences of `core/routing/RoutingBundle.kt` the screen says its own way, and the approved texts it says instead. */
private const val BUNDLE_NEWER = "Файл из более новой версии SenAWG — обновите приложение"
private const val NEWER_VERSION = "Файл сохранён другой версией SenAWG — обновите приложение"
private const val BUNDLE_BAD_RULES = "Не читаются правила маршрутизации — проверьте строки правил"
private const val SHAPE_ERROR = "Не похоже на правила: проверьте final, mode и списки"

/**
 * A `.json` picked in the system's file browser, read by the one implementation of the format
 * ([readBundle] in `core/routing/RoutingBundle.kt`): our bundle, the bare routing object the desktop also writes, or
 * nothing usable and why. The size and the extension are this side's own checks — their sentences do not change.
 */
fun parseRoutingFile(fileName: String?, bytes: ByteArray): FileResult {
    if (bytes.size > ROUTING_FILE_MAX) return FileResult.Err("Файл больше 1 МБ")
    val name = fileName?.trim()?.takeIf { it.isNotEmpty() }
    if (name != null && !name.lowercase(Locale.ROOT).endsWith(".json")) return FileResult.Err("Нужен файл .json")
    val text = bytes.toString(Charsets.UTF_8)
    return when (val read = readBundle(text)) {
        is BundleRead.Ok -> FileResult.Ok(read.routing, name)
        is BundleRead.Err -> FileResult.Err(fileRefusal(text, read))
    }
}

/**
 * A refusal as the screen says it. The place the parser named comes with the sentence; when the rules themselves do not
 * read, the first line at fault is named with its list — that is the line a person has to fix before the next try.
 */
private fun fileRefusal(text: String, error: BundleRead.Err): String {
    if (error.line == null && error.message == BUNDLE_BAD_RULES) {
        val bad = runCatching { appJson.parseToJsonElement(text) }.getOrNull().let(::badLineOf)
        return bad ?: SHAPE_ERROR
    }
    if (error.message == BUNDLE_NEWER) return NEWER_VERSION
    val place = if (error.line != null && error.column != null) " Строка ${error.line}, символ ${error.column}." else ""
    return error.message + place
}

/** The routing object a file holds — a bundle's `routing`, or the object itself — for the first bad line's name. */
private fun badLineOf(element: JsonElement?): String? {
    val obj = element as? JsonObject ?: return null
    val format = (obj["format"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    val routing = if (format == ROUTING_BUNDLE_FORMAT) obj["routing"] as? JsonObject else obj
    return routing?.let(::firstBadLine)
}
