package org.maeneko.senawg.core.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogStoreTest {
    @Test
    fun keysNeverReachTheJournal() {
        val log = LogStore()
        log.info("key " + "A".repeat(43) + "= and sen://AbCd_-123#ma7_a1b2c3.abcdefghijklmnop")
        val message = log.list().single().message
        assertFalse(message.contains("AAAA"))
        assertFalse(message.contains("sen://"))
        assertEquals("key [ключ скрыт] and [ключ скрыт]", message)
    }

    @Test
    fun ringKeepsTheNewestThousand() {
        val log = LogStore()
        repeat(MAX_LOG_ENTRIES + 5) { log.info("line $it") }
        val all = log.list()
        assertEquals(MAX_LOG_ENTRIES, all.size)
        assertEquals("line 5", all.first().message)
        assertEquals("line ${MAX_LOG_ENTRIES + 4}", all.last().message)
    }

    @Test
    fun filtersBySourceAndClears() {
        val log = LogStore()
        log.info("app")
        log.add(LogLevel.INFO, LogSource.TUNNEL, "daemon")
        assertEquals(listOf("daemon"), log.list(LogSource.TUNNEL).map { it.message })
        log.clear()
        assertTrue(log.list().isEmpty())
    }

    @Test
    fun repeatFilterWritesFirstThenOneSummaryPerWindow() {
        val f = RepeatFilter(windowMs = 30_000)
        val warn = LogDraft(LogLevel.WARN, LogSource.TUNNEL, "Failed to send")
        assertEquals(1, f.filter(listOf(warn), 0).size) // the first is written as is
        assertEquals(0, f.filter(List(1000) { warn }, 1_000).size) // the flood is counted
        val after = f.filter(emptyList(), 31_000)
        assertEquals("Failed to send — повторов за 31 с: 1000", after.single().message)
        assertEquals(0, f.filter(emptyList(), 62_000).size) // the quiet window ends
        assertEquals(1, f.filter(listOf(warn), 63_000).size) // and the next one starts over
    }

    @Test
    fun infoAlwaysPasses() {
        val f = RepeatFilter()
        val info = LogDraft(LogLevel.INFO, LogSource.TUNNEL, "Sending handshake initiation")
        assertEquals(3, f.filter(listOf(info, info, info), 0).size)
    }
}
