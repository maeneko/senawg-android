package org.maeneko.senawg.core.tunnel

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.maeneko.senawg.core.config.AwgParams
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.TunnelStats
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.log.LogLevel
import org.maeneko.senawg.core.log.LogStore
import org.maeneko.senawg.core.settings.UiSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val EPOCH = 1_700_000_000_000L

private fun tunnel(id: String, dns: List<String> = listOf("10.8.1.1")) = Tunnel(
    id = id, name = "Сервер $id", endpoint = "203.0.113.7:51820", address = "10.8.1.2/32", dns = dns,
    allowedIps = listOf("0.0.0.0/0", "::/0"), peerPublicKey = "k",
    awg = AwgParams(0, 0, 0, 0, 0, "1", "2", "3", "4", emptyMap()),
)

private class FakeRepo(var list: List<Tunnel>) : TunnelRepository {
    override fun tunnels() = list
    override fun secrets(id: String) = if (list.any { it.id == id }) TunnelSecrets("priv") else null
}

private class FakeBackend(private val clock: () -> Long) : TunnelBackend {
    override val networkAvailable = MutableStateFlow(true)
    val upCalls = mutableListOf<Triple<String, Boolean, List<String>>>()
    val downCalls = mutableListOf<String>()
    var failUp: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    var handshakeAgoSec: Long? = null // null = never
    var statsFails = false
    var rx = 0L
    var tx = 0L

    override suspend fun up(tunnel: Tunnel, secrets: TunnelSecrets, replace: Boolean): ActiveTunnel {
        upCalls += Triple(tunnel.id, replace, tunnel.dns)
        gate?.await()
        failUp?.let { throw it }
        return ActiveTunnel(tunnel.id, "tun0")
    }

    override suspend fun down(active: ActiveTunnel) {
        downCalls += active.id
    }

    override suspend fun stats(active: ActiveTunnel): TunnelStats {
        if (statsFails) error("gone")
        return TunnelStats(rx, tx, handshakeAgoSec?.let { clock() / 1000 - it } ?: 0)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TunnelManagerTest {
    private class Rig(testScope: TestScope, tunnels: List<Tunnel>, settings: UiSettings, hooks: TunnelHooks, probe: ProbeFn) {
        val clock = { EPOCH + testScope.testScheduler.currentTime }
        val backend = FakeBackend(clock)
        val repo = FakeRepo(tunnels)
        val log = LogStore(clock)
        var currentSettings = settings
        val manager = TunnelManager(testScope.backgroundScope, backend, repo, log, probe, { currentSettings }, hooks, clock)
    }

    private val okProbe: ProbeFn = { stats ->
        stats()
        ProbeResult(Outcome.OK, tcpMs = 42, dnsOk = true, udpDns = Outcome.OK, udpDnsServer = "10.8.1.1")
    }
    private val failProbe: ProbeFn = { ProbeResult(Outcome.TIMEOUT, dnsOk = false, txDelta = 5, rxDelta = 0) }

    private fun TestScope.rig(
        vararg ids: String,
        settings: UiSettings = UiSettings(),
        hooks: TunnelHooks = TunnelHooks(),
        probe: ProbeFn = okProbe,
    ) = Rig(this, ids.map { tunnel(it) }, settings, hooks, probe)

    private fun Rig.messages() = log.list().map { it.message }

    @Test
    fun connectsAndReportsUpAfterFreshHandshake() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        assertEquals(TunnelStatus.CONNECTING, r.manager.state.value.states["a"]!!.status)
        assertEquals("a", r.manager.state.value.activeId)

        r.backend.handshakeAgoSec = 3
        r.backend.rx = 10
        advanceTimeBy(1100)
        runCurrent()

        val s = r.manager.state.value.states["a"]!!
        assertEquals(TunnelStatus.UP, s.status)
        assertEquals(10L, s.stats!!.rxBytes)
        assertEquals(EPOCH, s.since) // the first poll runs as soon as the tunnel is up
        assertTrue(r.messages().any { it.startsWith("Рукопожатие выполнено") })
        assertTrue(r.messages().any { it.contains("доступен через туннель за 42 мс") })
        assertFalse(r.manager.state.value.busy)
    }

    @Test
    fun staleHandshakeGoesBackToConnecting() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        r.backend.handshakeAgoSec = 3
        advanceTimeBy(1100); runCurrent()
        assertEquals(TunnelStatus.UP, r.manager.state.value.states["a"]!!.status)

        r.backend.handshakeAgoSec = 400
        advanceTimeBy(1000); runCurrent()
        val s = r.manager.state.value.states["a"]!!
        assertEquals(TunnelStatus.CONNECTING, s.status)
        assertNull(s.since)
        assertTrue(r.messages().contains("Рукопожатие устарело — сервер не отвечает"))
    }

    @Test
    fun switchingReplacesTheRunningTunnel() = runTest {
        val r = rig("a", "b")
        r.manager.connect("a")
        r.manager.connect("b")
        assertEquals(listOf(Triple("a", false, listOf("10.8.1.1")), Triple("b", true, listOf("10.8.1.1"))), r.backend.upCalls)
        assertEquals(TunnelStatus.DOWN, r.manager.state.value.states["a"]!!.status)
        assertEquals(TunnelStatus.CONNECTING, r.manager.state.value.states["b"]!!.status)
        assertEquals("b", r.manager.state.value.activeId)
        assertTrue(r.messages().any { it.startsWith("Переключение на «Сервер b»") })
    }

    @Test
    fun connectingToTheActiveTunnelDoesNothing() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        r.manager.connect("a")
        assertEquals(1, r.backend.upCalls.size)
    }

    @Test
    fun failedConnectShowsTheError() = runTest {
        val r = rig("a")
        r.backend.failUp = IllegalStateException("порт занят")
        r.manager.connect("a")
        val s = r.manager.state.value.states["a"]!!
        assertEquals(TunnelStatus.ERROR, s.status)
        // Not in the catalog: «VPN не включился» on screen, its own words in the journal.
        assertEquals("TUN-07: VPN не включился — попробуйте ещё раз", s.error)
        assertNull(r.manager.state.value.activeId)
        assertFalse(r.manager.state.value.busy)
        assertTrue(r.log.list().any { it.level == LogLevel.ERROR && it.message == "[TUN-07] VPN не включился — попробуйте ещё раз · порт занят" })
    }

    @Test
    fun refusedPermissionIsNotAnError() = runTest {
        val r = rig("a")
        r.backend.failUp = UserCancelledException()
        r.manager.connect("a")
        assertEquals(TunnelStatus.DOWN, r.manager.state.value.states["a"]!!.status)
        assertTrue(r.log.list().none { it.level == LogLevel.ERROR })
    }

    @Test
    fun failedSwitchLeavesNothingRunning() = runTest {
        val r = rig("a", "b")
        r.manager.connect("a")
        r.backend.failUp = IllegalStateException("плохой конфиг")
        r.manager.connect("b")
        assertNull(r.manager.state.value.activeId)
        assertEquals(TunnelStatus.DOWN, r.manager.state.value.states["a"]!!.status)
        assertEquals(TunnelStatus.ERROR, r.manager.state.value.states["b"]!!.status)
        assertTrue(r.messages().contains("Прежний туннель остановлен — VPN выключен"))
        assertFalse(r.manager.state.value.switching)
    }

    @Test
    fun disconnectStopsAndPollingEnds() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        r.manager.disconnect("a")
        assertEquals(listOf("a"), r.backend.downCalls)
        assertEquals(TunnelStatus.DOWN, r.manager.state.value.states["a"]!!.status)
        assertNull(r.manager.state.value.activeId)
        r.backend.statsFails = true
        advanceTimeBy(3000); runCurrent()
        assertEquals(TunnelStatus.DOWN, r.manager.state.value.states["a"]!!.status) // nothing polls a stopped tunnel
    }

    @Test
    fun deadEngineIsReported() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        r.backend.statsFails = true
        advanceTimeBy(1100); runCurrent()
        val s = r.manager.state.value.states["a"]!!
        assertEquals(TunnelStatus.ERROR, s.status)
        assertEquals("TUN-08: VPN неожиданно отключился", s.error)
        assertNull(r.manager.state.value.activeId)
    }

    @Test
    fun secondOperationWhileBusyIsRefused() = runTest {
        val r = rig("a", "b")
        r.backend.gate = CompletableDeferred()
        val first = backgroundScope.launch { r.manager.connect("a") }
        runCurrent()
        assertTrue(r.manager.state.value.busy)
        val e = assertThrows(AppError::class.java) { kotlinx.coroutines.runBlocking { r.manager.connect("b") } }
        assertEquals(ErrorCode.TUN_04, e.code)
        r.backend.gate!!.complete(Unit)
        runCurrent()
        assertTrue(first.isCompleted)
        assertFalse(r.manager.state.value.busy)
    }

    @Test
    fun customDnsOverridesTheKeysDns() = runTest {
        val r = rig("a", settings = UiSettings(dnsCustom = listOf("9.9.9.9", "149.112.112.112")))
        r.manager.connect("a")
        assertEquals(listOf("9.9.9.9", "149.112.112.112"), r.backend.upCalls.single().third)
    }

    @Test
    fun missingNetworkShowsUpAndClears() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        assertNull(r.manager.state.value.degraded)
        r.backend.networkAvailable.value = false
        runCurrent()
        assertEquals(NO_NETWORK_MESSAGE, r.manager.state.value.degraded)
        r.backend.networkAvailable.value = true
        runCurrent()
        assertNull(r.manager.state.value.degraded)
    }

    @Test
    fun networkChangeBringsTheTunnelUpAgain() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        r.backend.handshakeAgoSec = 1 // still «fresh», which says nothing about the new network
        advanceTimeBy(1100); runCurrent()

        r.manager.networkChanged()
        runCurrent()

        assertEquals(listOf("a" to false, "a" to true), r.backend.upCalls.map { it.first to it.second })
        assertTrue(r.messages().contains("Сеть изменилась — переподключаюсь"))
    }

    @Test
    fun networkChangeAfterDisconnectDoesNothing() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        r.manager.disconnect("a")
        r.manager.networkChanged()
        advanceTimeBy(1000); runCurrent()
        assertEquals(1, r.backend.upCalls.size)
    }

    @Test
    fun repeatedFailedProbesMarkTheTunnelAsCarryingNothing() = runTest {
        val r = rig("a", settings = UiSettings(recheckSec = 30), probe = failProbe)
        r.manager.connect("a")
        r.backend.handshakeAgoSec = 1
        advanceTimeBy(1100); runCurrent()
        assertNull(r.manager.state.value.degraded) // the first probe (at the handshake) only goes to the journal
        advanceTimeBy(31_000); runCurrent()
        assertNull(r.manager.state.value.degraded) // one failure is a bad second
        advanceTimeBy(30_000); runCurrent()
        assertEquals(NO_TRAFFIC_MESSAGE, r.manager.state.value.degraded)
        assertTrue(r.log.list().any { it.level == LogLevel.WARN && it.message == NO_TRAFFIC_MESSAGE })
    }

    @Test
    fun recheckSecZeroProbesOnlyOnce() = runTest {
        var probes = 0
        val r = rig("a", settings = UiSettings(recheckSec = 0), probe = { probes++; ProbeResult(Outcome.OK, dnsOk = true) })
        r.manager.connect("a")
        r.backend.handshakeAgoSec = 1
        advanceTimeBy(300_000); runCurrent()
        assertEquals(1, probes)
    }

    @Test
    fun staleHookFiresOnceWhenNoHandshakeComes() = runTest {
        val calls = mutableListOf<String>()
        val r = rig("a", hooks = TunnelHooks(onStale = { calls += it }))
        r.manager.connect("a")
        advanceTimeBy(29_000); runCurrent()
        assertTrue(calls.isEmpty())
        advanceTimeBy(3_000); runCurrent()
        assertEquals(listOf("a"), calls)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(listOf("a"), calls) // once per connection
    }

    @Test
    fun beforeConnectFailureDoesNotStopTheConnect() = runTest {
        val r = rig("a", hooks = TunnelHooks(beforeConnect = { error("сервер ключей молчит") }))
        r.manager.connect("a")
        assertEquals("a", r.manager.state.value.activeId)
        assertTrue(r.messages().any { it.startsWith("Не удалось обновить настройки перед подключением: сервер ключей молчит") })
    }

    @Test
    fun revokedVpnTakesTheTunnelDown() = runTest {
        val r = rig("a")
        r.manager.connect("a")
        r.manager.onRevoked("Другое приложение заняло VPN")
        assertNull(r.manager.state.value.activeId)
        assertEquals(TunnelStatus.DOWN, r.manager.state.value.states["a"]!!.status)
        assertTrue(r.messages().contains("Другое приложение заняло VPN"))
    }

    @Test
    fun unknownTunnelIsRefused() = runTest {
        val r = rig("a")
        assertEquals(ErrorCode.TUN_01, assertThrows(AppError::class.java) { kotlinx.coroutines.runBlocking { r.manager.connect("zzz") } }.code)
    }
}
