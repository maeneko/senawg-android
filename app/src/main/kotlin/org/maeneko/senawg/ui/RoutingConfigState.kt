package org.maeneko.senawg.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.maeneko.senawg.core.routing.RouteAction
import org.maeneko.senawg.core.routing.RoutingList
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings

/** The two halves of «Конфигурация». */
enum class ConfigTab { Simple, Advanced }

/** A file loaded into the form: its name and the rules it holds, waiting to be kept or to replace the lists. */
data class LoadedFile(val name: String?, val routing: RoutingSettings)

/**
 * What «Конфигурация» keeps while it is open. It lives in the view model: the draft, the caret, the form and the open
 * questions survive a turn of the phone, as the screen's own remembered values cannot.
 */
class RoutingConfigState {
    var tab by mutableStateOf(ConfigTab.Simple)
    var note by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)

    /** The JSON being edited and the saved text it was taken from: equal means nothing is changed. */
    var jsonText by mutableStateOf("")
    var jsonBase by mutableStateOf("")
    var jsonField by mutableStateOf(TextFieldValue(""))
    var problem by mutableStateOf<JsonResult.Err?>(null)

    var form by mutableStateOf<SetFormState?>(null)

    /** «Создать» or «Импортировать»: the choice a new set begins with, open over the list of sets. */
    var newSetQuestion by mutableStateOf(false)

    /** Why the file picked for a new set was refused: said on «Простой», where the pick was made. */
    var fileProblem by mutableStateOf<String?>(null)

    /** A confirmation over everything: «Удалить набор?» names the set, «Отбросить изменения?» holds what to do next. */
    var deleteQuestion by mutableStateOf<String?>(null)
    var discardQuestion by mutableStateOf<(() -> Unit)?>(null)
    var discardMessage by mutableStateOf("")

    val jsonDirty: Boolean get() = jsonText != jsonBase

    /** «Продвинутый» reads the saved routing whenever the draft is clean; a changed draft is never thrown away. */
    fun enterAdvanced(routing: RoutingSettings) {
        if (jsonDirty) return
        val text = routingJsonText(routing)
        if (text == jsonText && jsonBase.isNotEmpty()) return
        jsonBase = text
        jsonText = text
        jsonField = TextFieldValue(text)
        problem = null
    }

    /** The rules are in force: the editor starts again from what was saved. */
    fun applied(routing: RoutingSettings) {
        val text = routingJsonText(routing)
        jsonBase = text
        jsonText = text
        jsonField = TextFieldValue(text)
        problem = null
        note = "Применено"
    }

    /** Typing in the editor: the phrase of a refusal stays, its line mark goes. */
    fun typed(value: TextFieldValue) {
        jsonField = value
        jsonText = value.text
        problem = problem?.copy(line = null, column = null)
    }

    /** A refusal that names a place: the caret goes to the start of that line and the line is selected whole. */
    fun refused(error: JsonResult.Err) {
        problem = error
        val line = error.line ?: return
        val range = lineSelection(jsonText, line)
        val from = range.first.coerceIn(0, jsonText.length)
        val to = (range.last + 1).coerceIn(from, jsonText.length)
        jsonField = TextFieldValue(jsonText, TextRange(from, to))
    }

    /** Another file fills the editor: the saved text stays as the base, so «изменено» lights up at once. */
    fun loadDraft(text: String) {
        jsonText = text
        jsonField = TextFieldValue(text)
        problem = null
    }

    /** The JSON draft stands in the way of an action: ask first. */
    fun ifJsonClean(message: String = "В редакторе есть изменения, которые ещё не применены. Если продолжить, они пропадут.", action: () -> Unit) {
        if (jsonDirty) askDiscard(message, action) else action()
    }

    fun askDiscard(message: String, action: () -> Unit) {
        discardMessage = message
        discardQuestion = action
    }
}

/**
 * One set being created or changed. Every list is kept as its arrays; the add field's text and its refusal are per list,
 * so a bad entry in «Через VPN» does not silence «В обход VPN».
 */
class SetFormState(
    val original: String?,
    name: String,
    through: RoutingList,
    bypass: RoutingList,
    block: List<String>,
    val base: RoutingSettings,
) {
    private val startName = name
    private val startThrough = through
    private val startBypass = bypass
    private val startBlock = block

    var name by mutableStateOf(name)
    var through by mutableStateOf(through)
    var bypass by mutableStateOf(bypass)
    var block by mutableStateOf(block)

    var nameError by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)

    private var addTexts by mutableStateOf<Map<RouteAction, String>>(emptyMap())
    private var addErrors by mutableStateOf<Map<RouteAction, String?>>(emptyMap())

    var picking by mutableStateOf<RouteAction?>(null)
    var preview by mutableStateOf<LoadedFile?>(null)
    var fileError by mutableStateOf<String?>(null)

    /** The keyboard comes up on the first opening only: after a turn it would cover the screen it just rebuilt. */
    var focusedOnce by mutableStateOf(false)

    /** A set saved in the `rules` mode keeps its ordered rules until a list is typed into. */
    val rulesMode: Boolean get() = base.mode == RoutingMode.RULES

    val dirty: Boolean
        get() = name.trim() != startName.trim() || through != startThrough || bypass != startBypass || block != startBlock

    val listsEmpty: Boolean
        get() = through.sites.isEmpty() && through.apps.isEmpty() && bypass.sites.isEmpty() && bypass.apps.isEmpty() && block.isEmpty()

    fun sites(action: RouteAction): List<String> = when (action) {
        RouteAction.PROXY -> through.sites
        RouteAction.DIRECT -> bypass.sites
        RouteAction.BLOCK -> block
    }

    fun apps(action: RouteAction): List<String> = when (action) {
        RouteAction.PROXY -> through.apps
        RouteAction.DIRECT -> bypass.apps
        RouteAction.BLOCK -> emptyList()
    }

    fun addText(action: RouteAction): String = addTexts[action].orEmpty()

    fun addError(action: RouteAction): String? = addErrors[action]

    /** A new character: its list's refusal goes at once, as a field's own error does. */
    fun type(action: RouteAction, text: String) {
        addTexts = addTexts + (action to text)
        if (addErrors[action] != null) addErrors = addErrors + (action to null)
        if (fileError != null) fileError = null
    }

    fun problem(action: RouteAction, message: String?) {
        addErrors = addErrors + (action to message)
    }

    fun add(action: RouteAction, entry: Entry) {
        when (entry) {
            is Entry.Site -> when (action) {
                RouteAction.PROXY -> through = through.copy(sites = through.sites + entry.value)
                RouteAction.DIRECT -> bypass = bypass.copy(sites = bypass.sites + entry.value)
                RouteAction.BLOCK -> block = block + entry.value
            }
            is Entry.App -> when (action) {
                RouteAction.PROXY -> through = through.copy(apps = through.apps + entry.value)
                RouteAction.DIRECT -> bypass = bypass.copy(apps = bypass.apps + entry.value)
                RouteAction.BLOCK -> Unit
            }
            else -> Unit
        }
        addTexts = addTexts + (action to "")
    }

    fun removeSite(action: RouteAction, value: String) {
        when (action) {
            RouteAction.PROXY -> through = through.copy(sites = through.sites - value)
            RouteAction.DIRECT -> bypass = bypass.copy(sites = bypass.sites - value)
            RouteAction.BLOCK -> block = block - value
        }
    }

    fun removeApp(action: RouteAction, value: String) {
        when (action) {
            RouteAction.PROXY -> through = through.copy(apps = through.apps - value)
            RouteAction.DIRECT -> bypass = bypass.copy(apps = bypass.apps - value)
            RouteAction.BLOCK -> Unit
        }
    }

    /** The routing this form stands for; the name is put in by the caller after it has been checked. */
    fun routing(name: String): RoutingSettings = routingOfForm(base, name, through, bypass, block)

    /** A file that fits: an empty form takes it at once, a form with anything in it is asked first. */
    fun offerFile(file: LoadedFile) {
        if (name.isBlank() && listsEmpty) adopt(file) else preview = file
    }

    fun adopt(file: LoadedFile) {
        val lists = listsOf(file.routing)
        through = lists.through
        bypass = lists.bypass
        block = lists.block
        if (name.isBlank()) name = file.name?.removeSuffix(".json").orEmpty().take(40)
        preview = null
        fileError = null
        addErrors = emptyMap()
        addTexts = emptyMap()
    }
}

/** The form for a new set: the current routing, its simple sites laid out into the lists it stands for. */
fun newSetForm(routing: RoutingSettings): SetFormState {
    val lists = listsOf(routing)
    return SetFormState(null, "", lists.through, lists.bypass, lists.block, routing)
}

/** The form for an existing set: its own snapshot, edited as lists. */
fun editSetForm(name: String, routing: RoutingSettings): SetFormState {
    val lists = listsOf(routing)
    return SetFormState(name, name, lists.through, lists.bypass, lists.block, routing)
}
