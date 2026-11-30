package org.maeneko.senawg.core.notify

import org.maeneko.senawg.core.ma7.AppNotice
import org.maeneko.senawg.core.ma7.Priority
import org.maeneko.senawg.core.sen.BlockReason
import org.maeneko.senawg.core.sen.SubscriptionView

/** What goes to the system's tray: an id to keep it from repeating, and the two lines a person reads. */
data class NotifyItem(val id: String, val title: String, val text: String?)

/** How many shown ids the settings keep: past this, the oldest go. */
const val NOTIFIED_KEEP = 100

/**
 * The important news of MA7 that was neither closed by the person nor shown before. Everything but [Priority.HIGH] is
 * left to the screens: only what the VPN depends on is worth a system notification.
 */
fun pendingNotices(notices: List<AppNotice>, dismissed: Set<String>, shown: Set<String>): List<NotifyItem> =
    notices
        .filter { it.priority == Priority.HIGH && it.id !in dismissed && it.id !in shown }
        .map { NotifyItem(it.id, it.title, it.text) }

/** Why a key stopped working, in the words of the app. */
private fun reasonText(reason: BlockReason): String = when (reason) {
    BlockReason.EXPIRED -> "Срок истёк"
    BlockReason.TRAFFIC -> "Закончился трафик"
    BlockReason.MANUAL -> "Заблокирован"
    BlockReason.API -> "Отключён на сервере"
}

/**
 * The keys the server blocked and the person has not been told about yet. The reason is part of the id, so a key that
 * ends for a second reason is news again.
 */
fun pendingBlocked(subs: List<SubscriptionView>, shown: Set<String>): List<NotifyItem> =
    subs.mapNotNull { sub ->
        val reason = sub.limits?.blocked ?: return@mapNotNull null
        val id = "key-${sub.id}-${reason.name.lowercase()}"
        if (id in shown) return@mapNotNull null
        NotifyItem(id, "Ключ не работает", "${reasonText(reason)} · ${sub.name}")
    }

/** The tail of the shown ids: the settings must not grow with every notice the app ever sent. */
fun trimmedShown(shown: List<String>): List<String> = shown.takeLast(NOTIFIED_KEEP)
