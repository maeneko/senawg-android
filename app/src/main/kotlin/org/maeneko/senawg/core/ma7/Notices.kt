package org.maeneko.senawg.core.ma7

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A notice on the main screen: from the app itself (a revoked key) or sent to it (an announcement, the subscription running out). */
data class AppNotice(
    val id: String,
    val tone: Tone,
    /** What comes first: HIGH — the subscription (running out, overdue), which the VPN depends on; NORMAL — announcements; LOW — confirmations. */
    val priority: Priority,
    val title: String,
    val text: String? = null,
    /** Opens a section of the app. */
    val action: NoticeAction? = null,
    val dismissible: Boolean = true,
    /** Epoch ms; within a priority, the newest is shown first. */
    val at: Long = 0,
)

enum class AppView { PROFILE, KEY, SETTINGS }

data class NoticeAction(val label: String, val view: AppView)

/** First look as the application starts, then every five minutes; the «Обновить» button in the panel asks at once. */
const val NOTICES_EVERY_MS = 5 * 60_000L

/** The app brought to the front checks again, but not more often than this. */
const val NOTICES_FOCUS_MS = 2 * 60_000L

/** These lead to «Профиль»: the subscription itself, not news about the service. `topup_rejected`: «Пополнить» in «Устройства». */
private val PROFILE_KINDS = setOf("ending", "overdue", "payment_ok", "payment_rejected", "topup_rejected")

/** Ids are kept in the settings: the account's name goes in them, never its token (what follows the dot of a login). */
private fun idOf(login: String, noticeId: String) = "ma7-${login.substringBefore('.')}-$noticeId"

/** The notices of every account as the main screen shows them. A login in the id keeps two accounts apart. */
fun toAppNotices(cache: Map<String, List<Ma7Notice>>): List<AppNotice> = cache.flatMap { (login, list) ->
    list.map {
        AppNotice(
            id = idOf(login, it.id), tone = it.tone, priority = it.priority, title = it.title, text = it.text,
            action = if (it.kind in PROFILE_KINDS) NoticeAction("Профиль", AppView.PROFILE) else null, at = it.at,
        )
    }
}

/**
 * What of the closed ones can go from settings: the notices of [login] that MA7 no longer sends (deleted, expired, an ended
 * subscription period). Called only with a fresh answer — a failed one proves nothing.
 */
fun forgotten(dismissed: List<String>, login: String, fresh: List<Ma7Notice>): List<String> {
    val prefix = "ma7-${login.substringBefore('.')}-"
    val live = fresh.map { idOf(login, it.id) }.toSet()
    return dismissed.filter { it.startsWith(prefix) && it !in live }
}

interface Ma7NoticesHost {
    fun accounts(): List<String>
    suspend fun fetch(login: String): List<Ma7Notice>
    fun dismissed(): List<String>
    fun forget(ids: List<String>)
    fun log(message: String)
    fun now(): Long = System.currentTimeMillis()
}

/** Keeps what MA7's notice center said, per account. Nothing is stored: a restart asks again. */
class Ma7Notices(private val scope: CoroutineScope, private val host: Ma7NoticesHost) {
    private val cache = MutableStateFlow<Map<String, List<Ma7Notice>>>(emptyMap())
    private val mutex = Mutex()
    private var job: Job? = null
    private var last = 0L

    /** The notices per account, for the main screen to filter by what was closed. */
    val notices: StateFlow<Map<String, List<Ma7Notice>>> = cache

    fun start() {
        if (job != null) return
        job = scope.launch {
            while (true) {
                refresh()
                delay(NOTICES_EVERY_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** The app came to the front, or an account was added: look again unless it was looked a moment ago. */
    fun poke() {
        val added = host.accounts().any { it !in cache.value }
        if (added || host.now() - last >= NOTICES_FOCUS_MS) scope.launch { refresh() }
    }

    suspend fun refresh() = mutex.withLock {
        last = host.now()
        val accounts = host.accounts()
        cache.value = cache.value.filterKeys { it in accounts }
        for (login in accounts) {
            try {
                val fresh = host.fetch(login)
                cache.value = cache.value + (login to fresh)
                val gone = forgotten(host.dismissed(), login, fresh)
                if (gone.isNotEmpty()) host.forget(gone)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep what was there: a network hiccup must not make the notices vanish and come back.
                // A login never answered still counts as asked, or every state change would ask it again.
                if (login !in cache.value) cache.value = cache.value + (login to emptyList())
                host.log("Уведомления MA7 не получены: ${e.message ?: e}")
            }
        }
    }
}
