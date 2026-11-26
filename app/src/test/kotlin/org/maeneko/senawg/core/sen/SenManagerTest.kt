package org.maeneko.senawg.core.sen

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maeneko.senawg.core.config.VpnLinkError
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.log.LogStore

@OptIn(ExperimentalCoroutinesApi::class)
class SenManagerTest {
    private class Rig(
        scope: kotlinx.coroutines.CoroutineScope,
        val servers: List<FakeSenServer> = listOf(FakeSenServer()),
        random: () -> Double = { 0.5 },
    ) {
        var clock = 1_700_000_000_000L
        val secrets = MemorySecrets()
        val tunnels = MemoryTunnels(secrets)
        val subs = MemorySubscriptions()
        val control = FakeControl()
        val log = LogStore()
        val clients = servers.associateWith { SenClient(it, JvmSenCrypto) }
        val manager = SenManager(
            scope,
            SenHost(
                request = { server, req -> clients.getValue(servers.first { it.addr in server.addrs }).request(server, req) },
                crypto = JvmSenCrypto, subs = subs, tunnels = tunnels, secrets = secrets, control = control, log = log,
                version = "0.1.0", now = { clock }, deviceId = { "dev-${it.size}" }, deviceName = { "Pixel" },
            ),
            random = random,
        )
        val server get() = servers.first()
        val sub get() = subs.subs.values.single()
        fun configRequests(server: FakeSenServer = this.server) = server.requests.count { it == "GET /sub/v1/config" }
    }

    private suspend inline fun <reified T : Throwable> assertFailsWith(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw e
        }
        throw AssertionError("expected ${T::class.simpleName}")
    }

    private fun TestScope.rig(server: FakeSenServer = FakeSenServer(), random: () -> Double = { 0.5 }) =
        Rig(backgroundScope, listOf(server), random)

    private fun TestScope.rig(servers: List<FakeSenServer>, random: () -> Double = { 0.5 }) =
        Rig(backgroundScope, servers, random)

    @Test
    fun importRegistersTheDeviceAndKeepsTheServers() = runTest {
        val r = rig()
        val key = r.manager.import(r.server.link(login = "ma7_3f9a1c"))

        assertEquals("Германия", key.tunnel.name)
        assertEquals(KeyBindings(1, 3), key.bindings)
        assertEquals("sen", key.tunnel.source?.kind)
        assertEquals(r.sub.id, key.tunnel.source?.subId)
        assertEquals("10.9.0.1/32", key.tunnel.address)
        assertEquals(1376, key.tunnel.mtu)

        // The server got the public halves, the device its own private ones.
        val dev = r.server.devices.getValue(1)
        assertEquals("android", dev.platform)
        assertEquals("Pixel", dev.name)
        assertEquals(JvmSenCrypto.ed25519Public(java.util.Base64.getDecoder().decode(r.secrets.get("sen-${r.sub.id}")!!.privateKey)).toList(), dev.authPub.toList())
        val wgPrivate = r.secrets.get(key.tunnel.id)!!.privateKey
        assertEquals(dev.wgPub, JvmSenCrypto.run { org.bouncycastle.crypto.params.X25519PrivateKeyParameters(java.util.Base64.getDecoder().decode(wgPrivate), 0).generatePublicKey().encoded.let { java.util.Base64.getEncoder().encodeToString(it) } })
        assertEquals(r.secrets.get(key.tunnel.id)!!.presharedKey, r.server.psk)

        assertEquals(SubscriptionStatus.OK, r.sub.status)
        assertEquals(1, r.sub.device)
        assertEquals("r1", r.sub.appliedRev)
        assertEquals("ma7_3f9a1c", r.sub.login)
        assertEquals(listOf("ma7_3f9a1c"), r.subs.kept)
        assertEquals(1_700_000_000L, r.sub.lastTs)
        assertEquals(listOf(r.sub.id), r.manager.state.value.subscriptions.map { it.id })
        assertTrue(r.manager.state.value.subscriptions.single().plain)
    }

    @Test
    fun severalServersAreNamedAfterTheKey() = runTest {
        val r = rig(FakeSenServer().apply { serverNames = listOf("Германия", "Нидерланды") })
        r.manager.import(r.server.link())
        assertEquals(listOf("Семья · Германия", "Семья · Нидерланды"), r.tunnels.tunnels.map { it.name })
        assertEquals(setOf(0, 1), r.sub.tunnels.keys)
    }

    @Test
    fun theSameLinkTwiceIsRefusedButBringsALogin() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        assertEquals(ErrorCode.KEY_14, assertFailsWith<VpnLinkError> { r.manager.import(r.server.link()) }.code)
        assertEquals(1, r.server.devices.size)

        r.manager.import(r.server.link(login = "ma7_3f9a1c"))
        assertEquals("ma7_3f9a1c", r.sub.login)
        assertEquals(1, r.server.devices.size)
    }

    @Test
    fun aKeyWithATokenReplacesTheLoginOfTheSameAccount() = runTest {
        val r = rig()
        r.manager.import(r.server.link(login = "ma7_3f9a1c"))
        r.manager.import(r.server.link(login = "ma7_3f9a1c.7K3MQX9P2HWDR4TN"))
        assertEquals("ma7_3f9a1c.7K3MQX9P2HWDR4TN", r.sub.login)
        assertEquals(listOf("ma7_3f9a1c.7K3MQX9P2HWDR4TN"), r.subs.kept)
    }

    @Test
    fun aFailedImportLeavesNothingAndGivesTheSlotBack() = runTest {
        val r = rig(FakeSenServer().apply { failRegisterConfig = true })
        val e = assertFailsWith<VpnLinkError> { r.manager.import(r.server.link()) }
        assertEquals(ErrorCode.KEY_03, e.code)
        assertTrue(r.tunnels.tunnels.isEmpty())
        assertTrue(r.secrets.map.isEmpty())
        assertTrue(r.subs.subs.isEmpty())
        assertEquals("DELETE /sub/v1/device", r.server.requests.last())
        assertTrue(r.server.devices.isEmpty())
    }

    @Test
    fun theDeviceLimitIsTheServersAnswer() = runTest {
        val r = rig(FakeSenServer().apply { limit = 0 })
        assertEquals(SenErrorCode.DEVICE_LIMIT, assertFailsWith<SenError> { r.manager.import(r.server.link()) }.server)
        assertTrue(r.secrets.map.isEmpty())
    }

    @Test
    fun peekCountsTheSlotsWithoutTakingOne() = runTest {
        val r = rig()
        assertEquals(KeyBindings(0, 3), r.manager.peek(r.server.link()))
        assertTrue(r.server.devices.isEmpty())
        r.server.down = true
        assertNull(r.manager.peek(r.server.link()))
    }

    @Test
    fun refreshWithTheSameRevChangesNothing() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.clock += 60_000
        assertEquals(SenOutcome.SAME, r.manager.refresh(r.sub.id))
        assertEquals(1_700_000_060L, r.sub.lastTs)
        assertEquals(SubscriptionStatus.OK, r.sub.status)
    }

    @Test
    fun thePlanReachesTheStateAndFollowsAnUnchangedRev() = runTest {
        val r = rig(FakeSenServer().apply {
            configExtra = mapOf("expires_at" to JsonPrimitive(1_800_000_000), "limit_bytes" to JsonPrimitive(50_000L))
        })
        r.manager.import(r.server.link())
        assertEquals(SenLimits(1_800_000_000_000L, 50_000L, null, null), r.manager.state.value.subscriptions.single().limits)

        // `used_bytes` grows while the rev stays: a plain refresh must still bring it in.
        r.server.configExtra = mapOf("used_bytes" to JsonPrimitive(7_000L), "blocked" to JsonPrimitive("traffic"))
        assertEquals(SenOutcome.SAME, r.manager.refresh(r.sub.id))
        assertEquals(SenLimits(null, null, 7_000L, BlockReason.TRAFFIC), r.sub.limits)
        assertEquals(r.sub.limits, r.manager.state.value.subscriptions.single().limits)
    }

    @Test
    fun theTimestampOnlyGoesUpEvenWithinASecond() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        val before = r.sub.lastTs
        repeat(3) { assertEquals(SenOutcome.SAME, r.manager.refresh(r.sub.id)) }
        assertEquals(before + 3, r.sub.lastTs)
    }

    @Test
    fun newSettingsReplaceTheTunnelsButKeepTheirIds() = runTest {
        val r = rig()
        val first = r.manager.import(r.server.link()).tunnel
        r.server.rev = "r2"
        r.server.serverNames = listOf("Франция")
        r.server.psk = key32(7)
        assertEquals(SenOutcome.APPLIED, r.manager.refresh(r.sub.id))
        val now = r.tunnels.tunnels.single()
        assertEquals(first.id, now.id)
        assertEquals("Франция", now.name)
        assertEquals("r2", r.sub.appliedRev)
        // The preshared key changed, so the stored one did too; the private key is the same.
        assertEquals(key32(7), r.secrets.get(now.id)!!.presharedKey)
        assertEquals(1, r.server.requests.count { it.endsWith("/register") })
    }

    @Test
    fun aRunningTunnelWaitsForTheNextConnect() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.control.active += t.id
        r.server.rev = "r2"
        r.server.serverNames = listOf("Франция")
        assertEquals(SenOutcome.PENDING, r.manager.refresh(r.sub.id))
        assertEquals("Германия", r.tunnels.tunnels.single().name)
        assertTrue(r.manager.state.value.subscriptions.single().pendingRev)

        // A connect about to be made takes them.
        assertEquals(SenOutcome.APPLIED, r.manager.refresh(r.sub.id, force = true))
        assertEquals("Франция", r.tunnels.tunnels.single().name)
        assertFalse(r.manager.state.value.subscriptions.single().pendingRev)
    }

    @Test
    fun aServerTheKeyNoLongerHasGoesAway() = runTest {
        val r = rig(FakeSenServer().apply { serverNames = listOf("Германия", "Нидерланды") })
        r.manager.import(r.server.link())
        val gone = r.sub.tunnels.getValue(1).tunnelId
        r.server.rev = "r2"
        r.server.serverNames = listOf("Германия")
        r.manager.refresh(r.sub.id)
        assertEquals(listOf("Германия"), r.tunnels.tunnels.map { it.name })
        assertEquals(listOf(gone), r.control.forgotten)
        assertEquals(setOf(0), r.sub.tunnels.keys)
    }

    @Test
    fun aRekeyReplacesTheDeviceKeyOnBothSides() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        val oldPrivate = r.secrets.get(t.id)!!.privateKey
        val oldPub = r.server.devices.getValue(1).wgPub
        r.server.rekeyRequests += 1
        // The rekey cannot wait for a quiet moment, even with the tunnel up; it ends the connection.
        r.control.active += t.id
        assertEquals(SenOutcome.REKEYED, r.manager.refresh(r.sub.id))
        assertNotEquals(oldPrivate, r.secrets.get(t.id)!!.privateKey)
        assertNotEquals(oldPub, r.server.devices.getValue(1).wgPub)
        assertEquals(1, r.control.reconnects)
    }

    @Test
    fun theRevokedDeviceLosesItsServersButKeepsTheAccount() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link(login = "ma7_3f9a1c")).tunnel
        r.server.gone += 1
        assertEquals(SenOutcome.FAILED, r.manager.refresh(r.sub.id))
        assertTrue(r.subs.subs.isEmpty())
        assertTrue(r.tunnels.tunnels.isEmpty())
        assertNull(r.secrets.get(t.id))
        assertTrue(r.secrets.map.isEmpty())
        assertEquals(listOf("ma7_3f9a1c"), r.subs.kept)
        assertEquals(listOf("Семья"), r.manager.state.value.revoked.map { it.name })
        assertEquals(listOf("ma7_3f9a1c"), r.manager.state.value.accounts)
    }

    @Test
    fun aRevokedKeyWhoseTunnelStaysUpIsOnlyMarked() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.server.gone += 1
        // A connect is under way and the tunnel cannot be taken down.
        r.control.active += t.id
        r.control.stuck = true
        assertEquals(SenOutcome.FAILED, r.manager.refresh(r.sub.id))
        assertEquals(SubscriptionStatus.REVOKED, r.sub.status)
        assertEquals(1, r.tunnels.tunnels.size)
        assertTrue(r.manager.state.value.revoked.isEmpty())

        // «Проверить снова» hears the 410 again, and finishes it.
        r.control.active.clear()
        assertEquals(SenOutcome.FAILED, r.manager.refresh(r.sub.id))
        assertTrue(r.subs.subs.isEmpty())
        assertEquals(1, r.manager.state.value.revoked.size)
    }

    @Test
    fun anUnknownDeviceIsMarkedNotDeleted() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.devices.clear()
        assertEquals(SenOutcome.FAILED, r.manager.refresh(r.sub.id))
        assertEquals(SubscriptionStatus.REVOKED, r.sub.status)
        assertEquals(1, r.tunnels.tunnels.size)
        // A key marked so is not asked again by the poll, and not before a connect.
        assertTrue(r.manager.state.value.revoked.isEmpty())
    }

    @Test
    fun noAnswerMeansOfflineAndTheServersStay() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.down = true
        assertEquals(SenOutcome.FAILED, r.manager.refresh(r.sub.id))
        assertEquals(SubscriptionStatus.OFFLINE, r.sub.status)
        assertEquals(1, r.tunnels.tunnels.size)
        r.server.down = false
        assertEquals(SenOutcome.SAME, r.manager.refresh(r.sub.id))
        assertEquals(SubscriptionStatus.OK, r.sub.status)
    }

    @Test
    fun anAnswerSignedByAnotherKeyIsNotBelieved() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.badSignature = true
        r.server.rev = "r2"
        assertEquals(SenOutcome.FAILED, r.manager.refresh(r.sub.id))
        assertEquals("r1", r.sub.appliedRev)
        assertTrue(r.log.list().any { it.message.contains("KEY-04") })
    }

    @Test
    fun aSignedAnswerToAnotherRequestIsNotBelieved() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.echoOffset = -5
        r.server.rev = "r2"
        assertEquals(SenOutcome.FAILED, r.manager.refresh(r.sub.id))
        assertEquals("r1", r.sub.appliedRev)
    }

    @Test
    fun theLinksOwnAddressesBackUpTheOnesFromTheConfig() = runTest {
        val server = FakeSenServer()
        val r = rig(server)
        r.manager.import(server.link())
        // The last config named an address that no longer answers; the link's own does.
        r.subs.save(r.sub.copy(endpoints = listOf("198.51.100.1:1")))
        server.reached.clear()
        assertEquals(SenOutcome.SAME, r.manager.refresh(r.sub.id))
        assertEquals(listOf(SenAddr("198.51.100.1", 1), server.addr), server.reached)
    }

    @Test
    fun devicesListsEveryoneAndMarksThisOne() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.devices[2] = FakeDevice(2, ByteArray(32), key32(1), "iPhone", "ios", "1.0")
        val list = r.manager.devices(r.sub.id)
        assertEquals(3, list.limit)
        assertEquals(listOf("Pixel", "iPhone"), list.devices.map { it.name })
        assertEquals(listOf(true, false), list.devices.map { it.current })
        assertNull(list.devices[1].lastSeen)
    }

    @Test
    fun unbindingTellsTheServerAndClearsThePhone() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link(login = "ma7_3f9a1c")).tunnel
        r.manager.removeSubscription(r.sub.id)
        assertTrue(r.server.devices.isEmpty())
        assertTrue(r.subs.subs.isEmpty())
        assertTrue(r.tunnels.tunnels.isEmpty())
        assertTrue(r.secrets.map.isEmpty())
        assertEquals(listOf(t.id), r.control.forgotten)
        assertEquals(listOf("ma7_3f9a1c"), r.subs.kept)
    }

    @Test
    fun unbindingWorksWhenTheServerCannotBeReached() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.down = true
        r.manager.removeSubscription(r.sub.id)
        assertTrue(r.subs.subs.isEmpty())
        assertTrue(r.log.list().any { it.message.contains("не подтвердил отвязку") })
    }

    @Test
    fun aRunningTunnelBlocksUnbinding() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.control.active += t.id
        assertEquals(ErrorCode.TUN_03, assertFailsWith<AppError> { r.manager.removeSubscription(r.sub.id) }.code)
        assertEquals(1, r.subs.subs.size)
    }

    @Test
    fun loggingOutKeepsTheKeyButNotTheAccount() = runTest {
        val r = rig()
        r.manager.import(r.server.link(login = "ma7_3f9a1c"))
        r.manager.logout("ma7_3f9a1c")
        assertNull(r.sub.login)
        assertTrue(r.subs.kept.isEmpty())
        assertTrue(r.manager.state.value.accounts.isEmpty())
    }

    @Test
    fun beforeConnectFetchesTheNewestSettings() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.server.rev = "r2"
        r.server.serverNames = listOf("Франция")
        r.clock += 2 * 60_000
        r.manager.beforeConnect(t.id)
        assertEquals("Франция", r.tunnels.tunnels.single().name)
    }

    @Test
    fun beforeConnectDoesNotAskAKeyCheckedAMomentAgo() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.server.rev = "r2"
        r.server.serverNames = listOf("Франция")
        r.clock += 30_000
        r.manager.beforeConnect(t.id)
        assertEquals("Германия", r.tunnels.tunnels.single().name)
    }

    @Test
    fun beforeConnectDoesNotWaitForeverForASilentServer() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.server.down = true
        r.clock += 2 * 60_000
        r.manager.beforeConnect(t.id)
        assertEquals(SubscriptionStatus.OFFLINE, r.sub.status)
    }

    @Test
    fun aStaleTunnelRefetchesOnceInAWhile() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.server.rev = "r2"
        r.server.serverNames = listOf("Франция")
        r.manager.onStale(t.id)
        assertEquals("Франция", r.tunnels.tunnels.single().name)
        // Applied while it ran with nothing to lose: the tunnel is brought up again with the new settings.
        assertEquals(1, r.control.reconnects)

        val asked = r.server.requests.size
        r.manager.onStale(t.id)
        assertEquals(asked, r.server.requests.size)
        r.clock += 3 * 60_000
        r.manager.onStale(t.id)
        assertTrue(r.server.requests.size > asked)
    }

    @Test
    fun theKeysAreAskedEveryQuarterOfAnHour() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.manager.start()
        val before = r.server.requests.count { it == "GET /sub/v1/config" }
        advanceTimeBy(6_000)
        assertEquals(before + 1, r.server.requests.count { it == "GET /sub/v1/config" })
        advanceTimeBy(SEN_POLL_MS)
        assertEquals(before + 2, r.server.requests.count { it == "GET /sub/v1/config" })
        r.manager.dispose()
    }

    @Test
    fun aRevokedKeyIsNotPolled() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.devices.clear()
        r.manager.refresh(r.sub.id)
        val asked = r.server.requests.size
        r.manager.start()
        advanceTimeBy(6_000)
        assertEquals(asked, r.server.requests.size)
        r.manager.dispose()
    }

    @Test
    fun aTickMayBeStretchedByTenPercentEitherWay() {
        assertEquals(810_000L, jittered(SEN_POLL_MS) { 0.0 })
        assertEquals(900_000L, jittered(SEN_POLL_MS) { 0.5 })
        assertEquals(990_000L, jittered(SEN_POLL_MS) { 1.0 })
        // Outside 0.0..1.0 is clamped rather than allowed to break the interval.
        assertEquals(900L, jittered(1_000L) { -1.0 })
        assertEquals(1_100L, jittered(1_000L) { 2.0 })
    }

    @Test
    fun pollNowAsksAKeyAtMostOnceAMinute() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        val before = r.configRequests()

        r.manager.pollNow("resume")
        runCurrent()
        assertEquals(before + 1, r.configRequests())

        // A second trigger inside the window is a no-op, not a queued request.
        r.manager.pollNow("resume")
        runCurrent()
        assertEquals(before + 1, r.configRequests())

        r.clock += 59_999
        r.manager.pollNow("network")
        runCurrent()
        assertEquals(before + 1, r.configRequests())

        r.clock += 1
        r.manager.pollNow("network")
        runCurrent()
        assertEquals(before + 2, r.configRequests())
    }

    @Test
    fun pollNowReturnsWithoutWaitingForTheAnswer() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.configDelayMs = 5_000
        val before = r.configRequests()

        r.manager.pollNow("resume")
        // The request has not even started: it belongs to the app's scope, not to the caller.
        assertEquals(before, r.configRequests())

        advanceTimeBy(6_000)
        assertEquals(before + 1, r.configRequests())
    }

    @Test
    fun pollNowSkipsARevokedKey() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        r.server.devices.clear()
        r.manager.refresh(r.sub.id)
        assertEquals(SubscriptionStatus.REVOKED, r.sub.status)
        val asked = r.server.requests.size

        r.manager.pollNow("resume")
        runCurrent()
        assertEquals(asked, r.server.requests.size)
    }

    @Test
    fun beforeConnectWaitsForARunningRefreshAndTakesItsRekey() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.control.active += t.id
        val oldKey = r.secrets.get(t.id)!!.privateKey
        r.server.rekeyRequests += 1
        r.server.serverNames = listOf("Франция")
        r.server.configDelayMs = 8_000
        r.clock += 2 * 60_000

        // A tick that runs long: beforeConnect must join it instead of sending a second request.
        val running = backgroundScope.async(start = CoroutineStart.UNDISPATCHED) { r.manager.refresh(r.sub.id) }
        r.manager.beforeConnect(t.id)

        assertEquals(SenOutcome.REKEYED, running.await())
        assertEquals("Франция", r.tunnels.tunnels.single().name)
        assertNotEquals(oldKey, r.secrets.get(t.id)!!.privateKey)
        assertEquals(1, r.configRequests())
    }

    @Test
    fun beforeConnectDoesNotWaitFifteenSecondsWhenNoRefreshRuns() = runTest {
        val r = rig()
        val t = r.manager.import(r.server.link()).tunnel
        r.server.rev = "r2"
        r.server.serverNames = listOf("Франция")
        r.server.configDelayMs = 60_000
        r.clock += 2 * 60_000

        val at = testScheduler.currentTime
        r.manager.beforeConnect(t.id)
        // Its own request is given the old five seconds, not the fifteen meant for a refresh already under way.
        assertTrue(testScheduler.currentTime - at <= 6_000)
        assertEquals("Германия", r.tunnels.tunnels.single().name)
    }

    @Test
    fun eachKeyKeepsItsOwnTick() = runTest {
        val a = FakeSenServer(port = 40123, secretSeed = 1)
        val b = FakeSenServer(port = 40124, secretSeed = 2)
        var draws = 0
        // A fixed source: the first key gets the shortest tick, the second the longest.
        val r = rig(listOf(a, b)) { if (draws++ == 0) 0.0 else 1.0 }
        r.manager.import(a.link(name = "А"))
        r.manager.import(b.link(name = "Б"))
        r.manager.start()

        advanceTimeBy(6_000)
        assertEquals(1, r.configRequests(a))
        assertEquals(1, r.configRequests(b))

        // One key is due again a little under fifteen minutes in, the other not yet: they no longer tick together.
        advanceTimeBy(810_000)
        assertEquals(setOf(1, 2), setOf(r.configRequests(a), r.configRequests(b)))

        advanceTimeBy(185_000)
        assertEquals(2, r.configRequests(a))
        assertEquals(2, r.configRequests(b))
        r.manager.dispose()
    }

    @Test
    fun aSilentKeyServerKeepsItsServersForThreeDaysOnly() = runTest {
        val r = rig()
        r.manager.import(r.server.link())
        val tunnel = r.tunnels.tunnels.single().id
        r.server.down = true
        r.clock += OFFLINE_GRACE_MS - 60_000
        r.manager.beforeConnect(tunnel) // still within the grace: the connect goes ahead
        assertEquals(SubscriptionStatus.OFFLINE, r.sub.status)
        r.clock += 2 * 60_000
        assertEquals(ErrorCode.KEY_21, assertFailsWith<org.maeneko.senawg.core.tunnel.ConnectRefused> { r.manager.beforeConnect(tunnel) }.code)
        r.server.down = false
        r.manager.beforeConnect(tunnel) // the server answered: the key works again
        assertEquals(SubscriptionStatus.OK, r.sub.status)
    }
}
