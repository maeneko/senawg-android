package org.maeneko.senawg.data

import java.io.File
import java.nio.file.Files
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.parseVpnLink
import org.maeneko.senawg.core.config.parseWgConfig
import org.maeneko.senawg.core.settings.ThemeMode
import org.maeneko.senawg.core.settings.UiSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** XOR is no protection, but it is enough to prove the file is not plain text and that the format round-trips. */
private class XorCipher : SecretCipher {
    override fun encrypt(plain: ByteArray) = plain.map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
    override fun decrypt(blob: ByteArray) = encrypt(blob)
}

private class BrokenCipher : SecretCipher {
    override fun encrypt(plain: ByteArray) = plain
    override fun decrypt(blob: ByteArray): ByteArray = error("key is gone")
}

private fun key(n: Int) = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { n.toByte() })
private val PRIV = key(1)
private val PUB = key(2)
private val PSK = key(3)
private val CONF = "[Interface]\nAddress = 10.8.1.2/32\nPrivateKey = $PRIV\nJc = 4\nS1 = 20\nS2 = 30\nH1 = 11\nH2 = 22\nH3 = 33\nH4 = 44\n\n[Peer]\nPublicKey = $PUB\nPresharedKey = $PSK\nEndpoint = 203.0.113.7:51820\n"

class StoresTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("senawg").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    @Test
    fun tunnelsAndKeysSurviveARestart() {
        val first = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher()))
        val t = first.add(parseWgConfig(CONF, "Test"))

        val second = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher()))
        assertEquals(listOf(t), second.tunnels())
        assertEquals(TunnelSecrets(PRIV, PSK), second.secrets(t.id))
    }

    @Test
    fun secretsAreNotStoredInTheClear() {
        val store = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher()))
        store.add(parseWgConfig(CONF, "Test"))
        val onDisk = File(dir, "secrets.bin").readText(Charsets.ISO_8859_1)
        assertFalse(onDisk.contains(PRIV))
        assertFalse(onDisk.contains(PSK))
        val tunnels = File(dir, "tunnels.json").readText()
        assertFalse(tunnels.contains(PRIV)) // public data only: the server's public key is there, the secrets are not
        assertFalse(tunnels.contains(PSK))
        assertTrue(tunnels.contains(PUB))
    }

    @Test
    fun removingATunnelRemovesItsKeys() {
        val store = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher()))
        val t = store.add(parseWgConfig(CONF, "Test"))
        store.remove(t.id)
        assertTrue(store.tunnels().isEmpty())
        assertNull(store.secrets(t.id))
        assertTrue(TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher())).tunnels().isEmpty())
    }

    @Test
    fun lostKeystoreKeyReadsAsNoSecrets() {
        TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher())).add(parseWgConfig(CONF, "Test"))
        val broken = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), BrokenCipher()))
        assertEquals(1, broken.tunnels().size) // the server stays in the list …
        assertNull(broken.secrets(broken.tunnels().single().id)) // … and asks to be imported again
    }

    @Test
    fun corruptFilesReadAsEmpty() {
        File(dir, "tunnels.json").writeText("{not json")
        assertTrue(TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher())).tunnels().isEmpty())
    }

    @Test
    fun tunnelsFileUsesTheDesktopsShape() {
        val store = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher()))
        store.add(parseWgConfig(CONF, "Test"))
        val json = File(dir, "tunnels.json").readText()
        assertTrue(json.contains("\"allowedIps\""))
        assertTrue(json.contains("\"peerPublicKey\""))
        assertTrue(json.contains("\"extra\":{}"))
        assertFalse(json.contains("null")) // absent optional fields are left out, as the desktop does
    }

    @Test
    fun settingsPersistAndAreSanitized() {
        val store = SettingsStore(dir)
        store.update { it.copy(theme = ThemeMode.DARK, dnsCustom = listOf("9.9.9.9"), recheckSec = 5) }
        assertEquals(30, store.current().recheckSec)
        store.flush() // the file is written a beat after the change, on another thread
        val reread = SettingsStore(dir).current()
        assertEquals(UiSettings(theme = ThemeMode.DARK, dnsCustom = listOf("9.9.9.9"), recheckSec = 30), reread)
    }

    @Test
    fun atomicWriteLeavesNoTempFile() {
        val store = SettingsStore(dir)
        store.update { it.copy(autoConnect = true) }
        store.flush()
        assertNotNull(File(dir, "settings.json").takeIf { it.exists() })
        assertFalse(File(dir, "settings.json.tmp").exists())
    }
}
