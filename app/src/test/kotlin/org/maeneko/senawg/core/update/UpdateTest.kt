package org.maeneko.senawg.core.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.maeneko.senawg.core.config.toHex
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.codedMessage
import org.maeneko.senawg.core.sen.JvmSenCrypto

class UpdateTest {
    @get:Rule val tmp = TemporaryFolder()

    private val seed = ByteArray(32) { (it + 7).toByte() }
    private val key = Base64.getEncoder().encodeToString(JvmSenCrypto.ed25519Public(seed))

    /** A zip's first bytes, then filler. */
    private val apk = byteArrayOf(0x50, 0x4b, 3, 4) + ByteArray(5000) { (it % 251).toByte() }

    private fun sign(name: String, bytes: ByteArray, os: String = UPDATE_OS): String {
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
        return Base64.getEncoder().encodeToString(JvmSenCrypto.ed25519Sign(seed, updateMessage(os, name, bytes.size.toLong(), sha).toByteArray()))
    }

    /** The site: answers the API, the file (with ranges, when [ranges]) and its signature. */
    private class FakeSite(val apk: ByteArray, val sig: String, val name: String, val latest: String = "0.2.0", val ranges: Boolean = true) : UpdateTransport {
        var api: String = """{"success":true,"os":"android","version":"$latest","url":"/downloads/releases/$latest/$name","os_version":null}"""
        var apiStatus = 200
        var cutAt = -1
        /** Where a pause stops it: the download is cancelled there, as a pause cancels it. */
        var cancelAt = -1
        var downloads = 0
        val froms = mutableListOf<Long>()

        override suspend fun get(url: String, max: Int): ByteArray = when {
            url.endsWith("/api/page/downloads/android") ->
                if (apiStatus == 200) api.toByteArray() else throw UpdateHttpException(apiStatus, "status $apiStatus")
            url.endsWith(".sig") -> sig.toByteArray()
            else -> throw UpdateHttpException(404, "404")
        }

        override suspend fun size(url: String): Long = apk.size.toLong()

        override suspend fun download(url: String, from: Long, begin: (Int, Long, Long) -> Unit, sink: (ByteArray, Int) -> Unit) {
            downloads++
            froms += from
            val start = if (ranges) from.toInt() else 0
            begin(if (from > 0 && ranges) 206 else 200, start.toLong(), (apk.size - start).toLong())
            var pos = start
            while (pos < apk.size) {
                val n = minOf(1000, apk.size - pos)
                if (cutAt in 1..pos && cutAt <= pos + 0 && cutAt != -1) {
                    cutAt = -1
                    throw IOException("connection reset")
                }
                sink(apk.copyOfRange(pos, pos + n), n)
                pos += n
                if (cutAt != -1 && pos >= cutAt) { cutAt = -1; throw IOException("connection reset") }
                if (cancelAt != -1 && pos >= cancelAt) { cancelAt = -1; throw CancellationException("paused") }
            }
        }
    }

    private fun source(site: UpdateSource.() -> Unit = {}, transport: UpdateTransport, current: String = "0.1.0") =
        UpdateSource(transport, JvmSenCrypto, current, tmp.newFolder(), keys = listOf(key), pause = {}).also(site)

    private val name = "SenAWG-0.2.0-android.apk"

    @Test fun newerVersionsAreRecognised() {
        assertTrue(isNewer("0.2.0", "0.1.0"))
        assertTrue(isNewer("1.2.10", "1.2.9"))
        assertFalse(isNewer("0.1.0", "0.1.0"))
        assertFalse(isNewer("0.1.0", "0.2.0"))
        assertTrue(isNewer("0.2.0", "0.2.0-beta.1"))
        assertFalse(isNewer("0.2.0-beta.1", "0.2.0"))
        assertTrue(isNewer("0.2.0-beta.10", "0.2.0-beta.2"))
        assertTrue(isNewer("v0.3", "0.2.9"))
    }

    @Test fun theMessageIsTheDesktops() {
        assertEquals("senawg-update-v1\nandroid\nSenAWG-0.2.0-android.apk\n12\nabc", updateMessage("android", name, 12, "abc"))
    }

    @Test fun aSignatureOfOurKeyVerifiesAndAnotherDoesNot() {
        val msg = updateMessage("android", name, 5, "00")
        val sig = Base64.getEncoder().encodeToString(JvmSenCrypto.ed25519Sign(seed, msg.toByteArray()))
        assertTrue(verifyUpdate(JvmSenCrypto, msg, sig, listOf(key)))
        assertFalse(verifyUpdate(JvmSenCrypto, msg + "x", sig, listOf(key)))
        assertFalse(verifyUpdate(JvmSenCrypto, msg, sig, listOf(UPDATE_KEYS[0])))
        assertFalse(verifyUpdate(JvmSenCrypto, msg, "not base64!", listOf(key)))
        assertFalse(verifyUpdate(JvmSenCrypto, msg, Base64.getEncoder().encodeToString(ByteArray(10)), listOf(key)))
    }

    @Test fun aNewerVersionIsFoundAndDownloadedAndVerified() = runBlocking {
        val site = FakeSite(apk, sign(name, apk), name)
        val s = source(transport = site)
        val found = s.check()!!
        assertEquals("0.2.0", found.version)
        assertEquals(apk.size.toLong(), found.total)
        var last = 0L
        val file = s.download(found) { received, _ -> last = received }
        assertEquals(name, file.name)
        assertTrue(apk.contentEquals(file.readBytes()))
        assertEquals(apk.size.toLong(), last)
    }

    @Test fun nothingNewerIsNull() = runBlocking {
        assertNull(source(transport = FakeSite(apk, "", name), current = "0.2.0").check())
        assertNull(source(transport = FakeSite(apk, "", name), current = "0.3.0").check())
    }

    @Test fun aSiteThatDoesNotKnowAndroidYetIsNotAnError() = runBlocking {
        val site = FakeSite(apk, "", name).apply { apiStatus = 400 }
        assertNull(source(transport = site).check())
    }

    @Test fun aSiteWithNoApkUploadedYetIsNotAnError() = runBlocking {
        val site = FakeSite(apk, "", name).apply { apiStatus = 404 }
        assertNull(source(transport = site).check())
    }

    @Test fun otherServerFailuresAreErrors() {
        val site = FakeSite(apk, "", name).apply { apiStatus = 502 }
        val e = runCatching { runBlocking { source(transport = site).check() } }.exceptionOrNull()
        assertTrue(e is UpdateException)
        assertEquals(ErrorCode.UPD_02, (e as UpdateException).code)
        assertEquals("HTTP 502", e.detail)
    }

    @Test fun onlyOurOwnInstallerOnOurOwnSiteIsOffered() {
        fun check(url: String): Throwable? = runCatching {
            runBlocking { source(transport = FakeSite(apk, "", name).apply { api = """{"success":true,"version":"0.2.0","url":"$url"}""" }).check() }
        }.exceptionOrNull()
        assertTrue((check("https://evil.example/downloads/$name") as UpdateException).code == ErrorCode.UPD_06)
        assertTrue((check("/downloads/other.apk") as UpdateException).code == ErrorCode.UPD_07)
        // An older installer under a newer number.
        assertTrue((check("/downloads/SenAWG-0.0.9-android.apk") as UpdateException).code == ErrorCode.UPD_08)
    }

    @Test fun aFileSignedByAnotherKeyIsThrownAway() {
        val other = ByteArray(32) { 99 }
        val bad = Base64.getEncoder().encodeToString(JvmSenCrypto.ed25519Sign(other, "x".toByteArray()))
        val site = FakeSite(apk, bad, name)
        val s = source(transport = site)
        val e = runCatching { runBlocking { s.download(s.check()!!) { _, _ -> } } }.exceptionOrNull()
        assertTrue((e as UpdateException).code == ErrorCode.UPD_15)
        assertEquals(0, tmp.root.walkTopDown().count { it.isFile })
    }

    @Test fun aFileThatIsNotAnApkIsThrownAway() {
        val junk = ByteArray(3000) { 7 }
        val site = FakeSite(junk, sign(name, junk), name)
        val s = source(transport = site)
        val e = runCatching { runBlocking { s.download(s.check()!!) { _, _ -> } } }.exceptionOrNull()
        assertTrue((e as UpdateException).code == ErrorCode.UPD_12)
    }

    @Test fun aSignatureMadeForAnotherSystemDoesNotCount() {
        val site = FakeSite(apk, sign(name, apk, os = "linux"), name)
        val s = source(transport = site)
        val e = runCatching { runBlocking { s.download(s.check()!!) { _, _ -> } } }.exceptionOrNull()
        assertTrue((e as UpdateException).code == ErrorCode.UPD_15)
    }

    @Test fun aDroppedConnectionResumesFromWhereItStopped() = runBlocking {
        val site = FakeSite(apk, sign(name, apk), name).apply { cutAt = 2500 }
        val s = source(transport = site)
        val file = s.download(s.check()!!) { _, _ -> }
        assertTrue(apk.contentEquals(file.readBytes()))
        assertEquals(2, site.downloads)
        assertEquals(0L, site.froms[0])
        assertTrue(site.froms[1] in 2000L..3000L)
    }

    @Test fun aServerThatIgnoresRangesStartsOver() = runBlocking {
        val site = FakeSite(apk, sign(name, apk), name, ranges = false).apply { cutAt = 2500 }
        val s = source(transport = site)
        val file = s.download(s.check()!!) { _, _ -> }
        assertTrue(apk.contentEquals(file.readBytes()))
    }

    @Test fun aPausedDownloadKeepsWhatCameAndGoesOnFromIt() = runBlocking {
        val site = FakeSite(apk, sign(name, apk), name).apply { cancelAt = 3000 }
        val s = source(transport = site)
        val found = s.check()!!
        assertTrue(runCatching { s.download(found) { _, _ -> } }.exceptionOrNull() is CancellationException)
        val file = s.download(found) { _, _ -> }
        assertTrue(apk.contentEquals(file.readBytes()))
        assertEquals(listOf(0L, 3000L), site.froms)
    }

    // ---- the state machine

    private class Host(val found: Found?, val auto: Boolean = false) : UpdateHost {
        var checkFails: Exception? = null
        var downloadFails: Exception? = null
        var installFails: Exception? = null
        var installed: String? = null
        val logs = mutableListOf<String>()
        override suspend fun check(): Found? = checkFails?.let { throw it } ?: found
        override suspend fun download(found: Found, report: (Long, Long) -> Unit): File {
            downloadFails?.let { throw it }
            report(found.total / 2, found.total)
            return File("update.apk")
        }
        override suspend fun install(version: String, file: File) { installFails?.let { throw it }; installed = version }
        override fun downloadsByItself() = auto
        override fun log(level: String, message: String) { logs += "$level: $message" }
        override fun now() = 1234L
    }

    @Test fun noUpdateEndsIdleWithTheTimeOfTheCheck() = runBlocking {
        val u = Updater(Host(null))
        u.check()
        assertEquals(UpdateState.Idle(1234L), u.state.value)
    }

    @Test fun aFoundUpdateWaitsForTheButtonWhenNotAutomatic() = runBlocking {
        val u = Updater(Host(Found("0.2.0", 100)))
        u.check()
        assertEquals(UpdateState.Available("0.2.0", 100), u.state.value)
        u.download()
        assertEquals(UpdateState.Ready("0.2.0"), u.state.value)
    }

    @Test fun anAutomaticUpdateDownloadsByItself() = runBlocking {
        val u = Updater(Host(Found("0.2.0", 100), auto = true))
        u.check()
        assertEquals(UpdateState.Ready("0.2.0"), u.state.value)
    }

    @Test fun installingReachesTheHostOnlyFromReady() = runBlocking {
        val host = Host(Found("0.2.0", 100))
        val u = Updater(host)
        u.install()
        assertNull(host.installed)
        u.check(); u.download(); u.install()
        assertEquals("0.2.0", host.installed)
    }

    @Test fun aDeclinedInstallGoesBackToReadyWithTheReason() = runBlocking {
        val host = Host(Found("0.2.0", 100), auto = true).apply { installFails = InstallCancelled(ErrorCode.PRM_05) }
        val u = Updater(host)
        u.check(); u.install()
        assertEquals(UpdateState.Ready("0.2.0", codedMessage(ErrorCode.PRM_05)), u.state.value)
    }

    @Test fun failuresAreShownAndCanBeRetried() = runBlocking {
        val host = Host(Found("0.2.0", 100)).apply { checkFails = UpdateException(ErrorCode.UPD_02, detail = "HTTP 502") }
        val u = Updater(host)
        u.check()
        assertEquals(UpdateState.Failed("UPD-02: Сервер обновлений ответил ошибкой — попробуйте позже"), u.state.value)
        host.checkFails = null
        u.check()
        assertEquals(UpdateState.Available("0.2.0", 100), u.state.value)
    }

    @Test fun aCheckDuringADownloadIsIgnored() = runBlocking {
        val u = Updater(Host(Found("0.2.0", 100)))
        u.check()
        u.check()
        assertEquals(UpdateState.Available("0.2.0", 100), u.state.value)
    }

    /** Half the file, then (the first time) waits until cancelled — as a download a pause stops. */
    private class SlowHost : UpdateHost {
        var calls = 0
        override suspend fun check() = Found("0.2.0", 100)
        override suspend fun download(found: Found, report: (Long, Long) -> Unit): File {
            calls++
            report(50, 100)
            if (calls == 1) awaitCancellation()
            report(100, 100)
            return File("update.apk")
        }
        override suspend fun install(version: String, file: File) {}
        override fun downloadsByItself() = false
        override fun log(level: String, message: String) {}
    }

    @Test fun aPauseStopsTheDownloadAndItGoesOnLater() = runBlocking {
        val host = SlowHost()
        val u = Updater(host)
        u.check()
        val run = launch { u.download() }
        while (u.state.value != UpdateState.Downloading("0.2.0", 50, 100)) yield()
        u.pause()
        run.join()
        assertEquals(UpdateState.Paused("0.2.0", 50, 100), u.state.value)
        // Only the download stopped, not whoever started it.
        assertFalse(run.isCancelled)
        u.download()
        assertEquals(UpdateState.Ready("0.2.0"), u.state.value)
        assertEquals(2, host.calls)
    }

    @Test fun onlyADownloadCanBePaused() = runBlocking {
        val u = Updater(Host(Found("0.2.0", 100)))
        u.check()
        u.pause()
        assertEquals(UpdateState.Available("0.2.0", 100), u.state.value)
    }
}
