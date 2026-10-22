package org.maeneko.senawg.core.errors

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AppErrorTest {
    @Test
    fun theMessageIsTheCodeAndTheText() {
        val e = AppError(ErrorCode.REP_03, mapOf("max" to "4000"), "5000 символов")
        assertEquals("REP-03: Сообщение — до 4000 символов", e.message)
        assertEquals("Сообщение — до 4000 символов", e.text)
        assertEquals("[REP-03] Сообщение — до 4000 символов · 5000 символов", failureLine(e))
    }

    @Test
    fun aMessageSplitsIntoItsCodeAndText() {
        assertEquals(CodedText(ErrorCode.KEY_08, "Достигнут лимит"), splitErrorCode("KEY-08: Достигнут лимит"))
        // Not a code of the catalog: the text as it is.
        assertEquals(CodedText(null, "ABC-99: что-то"), splitErrorCode("ABC-99: что-то"))
        assertNull(splitErrorCode("просто текст").code)
    }

    @Test
    fun whatTheCatalogDoesNotKnowIsErr00WithItsWordsInTheJournal() {
        val e = IOException("connection reset").asAppError()
        assertEquals(ErrorCode.ERR_00, e.code)
        assertEquals("connection reset", e.detail)
        assertEquals("[ERR-00] Что-то пошло не так — пришлите репорт из журнала · connection reset", failureLine(IOException("connection reset")))
        assertEquals(ErrorCode.UPD_01, IOException("x").asAppError(ErrorCode.UPD_01).code)
    }

    @Test
    fun aCodedMessageFromElsewhereKeepsItsCode() {
        val coded = IOException(codedMessage(ErrorCode.UPD_11))
        assertEquals(ErrorCode.UPD_11, coded.asAppError(ErrorCode.UPD_01).code)
        assertEquals(coded.message, coded.shownMessage())
        val own = AppError(ErrorCode.TUN_03)
        assertSame(own, own.asAppError())
    }

    @Test
    fun theCatalogIsTheDesktops() {
        assertEquals("Что-то пошло не так — пришлите репорт из журнала", ErrorCode.ERR_00.text)
        assertEquals(ErrorKind.INTERNAL, ErrorCode.RTE_14.kind)
        assertEquals(ErrorKind.LOG, ErrorCode.NET_10.kind)
        assertEquals(ErrorCode.TUN_16, ErrorCode.of("TUN-16"))
    }
}
