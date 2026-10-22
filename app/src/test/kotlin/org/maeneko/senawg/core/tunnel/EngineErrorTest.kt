package org.maeneko.senawg.core.tunnel

import org.junit.Assert.assertEquals
import org.junit.Test
import org.maeneko.senawg.core.errors.ErrorCode

class EngineErrorTest {
    private fun code(words: String) = engineError(Exception(words)).code

    @Test
    fun theEnginesWordsFindTheirCode() {
        assertEquals(ErrorCode.NET_04, code("система не дала исключить сокет туннеля из VPN"))
        assertEquals(ErrorCode.RTE_15, code("нет DNS-серверов сети"))
        assertEquals(ErrorCode.RTE_14, code("параметры маршрутизации: не задано, куда идёт остальное"))
        assertEquals(ErrorCode.RTE_17, code("слишком много адресов для отдельных маршрутов"))
        assertEquals(ErrorCode.TUN_17, code("UAPI: invalid key"))
        assertEquals("UAPI: invalid key", engineError(Exception("UAPI: invalid key")).detail)
    }
}
