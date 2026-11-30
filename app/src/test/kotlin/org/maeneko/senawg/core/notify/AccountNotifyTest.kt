package org.maeneko.senawg.core.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maeneko.senawg.core.ma7.AppNotice
import org.maeneko.senawg.core.ma7.Priority
import org.maeneko.senawg.core.ma7.Tone
import org.maeneko.senawg.core.sen.BlockReason
import org.maeneko.senawg.core.sen.SenLimits
import org.maeneko.senawg.core.sen.SubscriptionStatus
import org.maeneko.senawg.core.sen.SubscriptionView

private fun notice(id: String, priority: Priority, text: String? = null) =
    AppNotice(id = id, tone = Tone.INFO, priority = priority, title = "заголовок $id", text = text)

private fun key(id: String, blocked: BlockReason?, name: String = "ключ $id") =
    SubscriptionView(
        id = id, name = name, status = SubscriptionStatus.OK, pendingRev = false, plain = false, checkedAt = 0,
        limits = blocked?.let { SenLimits(blocked = it) },
    )

class AccountNotifyTest {
    @Test
    fun onlyHighIsWorthTheTray() {
        val notices = listOf(
            notice("high", Priority.HIGH, "подписка кончается"),
            notice("normal", Priority.NORMAL),
            notice("low", Priority.LOW),
        )
        assertEquals(listOf(NotifyItem("high", "заголовок high", "подписка кончается")), pendingNotices(notices, emptySet(), emptySet()))
    }

    @Test
    fun whatThePersonClosedIsNotShown() {
        val notices = listOf(notice("a", Priority.HIGH), notice("b", Priority.HIGH))
        assertEquals(listOf("b"), pendingNotices(notices, setOf("a"), emptySet()).map { it.id })
    }

    @Test
    fun whatWasAlreadyShownIsNotRepeated() {
        val notices = listOf(notice("a", Priority.HIGH), notice("b", Priority.HIGH))
        assertEquals(emptyList<String>(), pendingNotices(notices, emptySet(), setOf("a", "b")).map { it.id })
    }

    @Test
    fun everyBlockReasonIsItsOwnNews() {
        val subs = BlockReason.entries.map { key("k-${it.name}", it) }
        val items = pendingBlocked(subs, emptySet())
        assertEquals(BlockReason.entries.size, items.size)
        assertEquals(items.size, items.map { it.id }.distinct().size)
        assertTrue(items.all { it.title == "Ключ не работает" })
        assertEquals(
            listOf("Срок истёк · ключ k-EXPIRED", "Закончился трафик · ключ k-TRAFFIC", "Заблокирован · ключ k-MANUAL", "Отключён на сервере · ключ k-API"),
            items.map { it.text },
        )
    }

    @Test
    fun aBlockedKeyIsNotRepeatedAndAnUnblockedOneIsSilent() {
        val subs = listOf(key("a", BlockReason.EXPIRED), key("b", BlockReason.API), key("c", null))
        val first = pendingBlocked(subs, emptySet())
        assertEquals(2, first.size)
        val again = pendingBlocked(subs, first.map { it.id }.toSet())
        assertEquals(emptyList<NotifyItem>(), again)
        assertEquals(emptyList<NotifyItem>(), pendingBlocked(listOf(key("c", null)), emptySet()))
    }

    @Test
    fun shownIdsKeepTheNewestHundred() {
        val all = (1..120).map { "id$it" }
        val kept = trimmedShown(all)
        assertEquals(NOTIFIED_KEEP, kept.size)
        assertEquals("id21", kept.first())
        assertEquals("id120", kept.last())
        assertEquals(emptyList<String>(), trimmedShown(emptyList()))
    }

    @Test
    fun emptyInputsGiveNothing() {
        assertEquals(emptyList<NotifyItem>(), pendingNotices(emptyList(), emptySet(), emptySet()))
        assertEquals(emptyList<NotifyItem>(), pendingBlocked(emptyList(), emptySet()))
    }
}
