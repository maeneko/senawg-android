package org.maeneko.senawg.data

import java.io.File
import java.nio.file.Files
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.jsonObject
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.parseVpnLink
import org.maeneko.senawg.core.config.parseWgConfig
import org.maeneko.senawg.core.routing.ROUTING_DEFAULTS
import org.maeneko.senawg.core.routing.RoutingList
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.SimpleRouting
import org.maeneko.senawg.core.settings.ThemeMode
import org.maeneko.senawg.core.settings.UiSettings
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
    fun aZeroedFileIsKeptBesideTheDefault() {
        // The shape an unsynced rename leaves after an unclean shutdown: the right size, NUL instead of JSON.
        val zeroed = ByteArray(944)
        File(dir, "tunnels.json").writeBytes(zeroed)
        assertTrue(TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher())).tunnels().isEmpty())
        val kept = File(dir, "tunnels.json.bad")
        assertTrue(kept.exists())
        assertArrayEquals(zeroed, kept.readBytes())
    }

    @Test
    fun anUnfinishedWriteIsRecoveredInsteadOfTheBrokenFile() {
        val store = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher()))
        store.add(parseWgConfig(CONF, "Test"))
        // What a write killed before its move leaves: the whole document in .tmp, the old file damaged.
        val whole = File(dir, "tunnels.json").readText()
        File(dir, "tunnels.json.tmp").writeText(whole)
        File(dir, "tunnels.json").writeBytes(ByteArray(944))
        val reread = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher())).tunnels()
        assertEquals(1, reread.size)
        // The unfinished copy was whole: nothing is kept aside as broken.
        assertFalse(File(dir, "tunnels.json.bad").exists())
        assertFalse(File(dir, "tunnels.json.tmp").exists())
    }

    @Test
    fun aKeyFileThatReadsAgainIsNoLongerReported() {
        val keys = JsonFile(File(dir, "keys.json"), ListSerializer(String.serializer()), what = "ключи") { emptyList() }
        File(dir, "keys.json").writeBytes(ByteArray(944))
        assertEquals(emptyList<String>(), keys.read())
        assertTrue(StoreHealth.problems.value.any { it.name == "keys.json" && it.what == "ключи" })
        keys.write(listOf("a"))
        assertFalse(StoreHealth.problems.value.any { it.name == "keys.json" })
    }

    @Test
    fun theKeptBrokenCopyIsTheFirstOne() {
        File(dir, "tunnels.json").writeText("{not json")
        TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher())).tunnels()
        File(dir, "tunnels.json").writeText("{still not json")
        TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher())).tunnels()
        assertEquals("{not json", File(dir, "tunnels.json.bad").readText())
    }

    @Test
    fun aReadableFileIsNotKeptAsBroken() {
        val store = TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher()))
        store.add(parseWgConfig(CONF, "Test"))
        TunnelStore(dir, SecretStore(File(dir, "secrets.bin"), XorCipher())).tunnels()
        assertFalse(File(dir, "tunnels.json.bad").exists())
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

    @Test
    fun oldSettingsAreMigratedAndTheOldFileBackedUp() {
        val old = """{"traffic":"split","theme":"dark","routing":{"name":"Дом","mode":"lists","final":"direct",""" +
            """"simple":{"kind":"except","sites":"ozon.ru"},"proxy":"# note\nsuffix:youtube.com\nprocessName:org.telegram.messenger",""" +
            """"direct":"suffix:ozon.ru","block":"","rules":[{"name":"R","action":"proxy","lines":"suffix:a.com"}]}}"""
        File(dir, "settings.json").writeText(old)

        val store = SettingsStore(dir)
        val s = store.current()
        assertEquals(ThemeMode.DARK, s.theme)
        assertEquals(RoutingMode.LISTS, s.routing.mode)
        assertEquals(listOf("# note", "suffix:youtube.com"), s.routing.through.sites)
        assertEquals(listOf("org.telegram.messenger"), s.routing.through.apps)
        assertEquals(listOf("ozon.ru"), s.routing.simple.sites)
        assertEquals(listOf("suffix:a.com"), s.routing.rules.single().lines)

        store.flush()
        assertEquals(old, File(dir, "settings.v1.bak").readText())
        val written = File(dir, "settings.json").readText()
        val routing = appJson.parseToJsonElement(written).jsonObject["routing"]!!.jsonObject
        assertTrue(routing.containsKey("through"))
        assertTrue(routing.containsKey("bypass"))
        assertTrue(routing.containsKey("block"))
        // The flat mirrors are no longer written: 0.9.2 cannot read the rest of the new shape anyway.
        assertFalse(routing.containsKey("proxy"))
        assertFalse(routing.containsKey("direct"))
        assertFalse(routing.containsKey("blockText"))
        assertEquals(s.routing, SettingsStore(dir).current().routing)
    }

    @Test
    fun aNewFileIsNotCopiedAsTheOldBackup() {
        val store = SettingsStore(dir)
        store.update { it.copy(autoConnect = true) }
        store.flush()
        assertFalse(File(dir, "settings.v1.bak").exists())
        // The second write sees a file, but it is already the nested shape: still no copy.
        store.update { it.copy(autoConnect = false) }
        store.flush()
        assertFalse(File(dir, "settings.v1.bak").exists())
    }

    @Test
    fun routingIsRecoveredWhenOtherSettingsCannotBeRead() {
        val old = """{"navBlur":"x","routing":{"final":"proxy","proxy":"suffix:a.com","direct":"","block":""}}"""
        File(dir, "settings.json").writeText(old)

        val store = SettingsStore(dir)
        assertEquals(listOf("suffix:a.com"), store.current().routing.through.sites)
        assertFalse(store.routingUnread.value)
        store.update { it.copy(autoConnect = true) }
        store.flush()
        val written = File(dir, "settings.json").readText()
        assertTrue(written.contains("\"suffix:a.com\""))
        assertTrue(written.contains("\"autoConnect\":true"))
    }

    @Test
    fun unreadableRoutingIsKeptUntilThePersonChangesIt() {
        val old = """{"theme":"dark","routing":{"final":"proxy","proxy":"bad:x","direct":"","block":""}}"""
        File(dir, "settings.json").writeText(old)

        val store = SettingsStore(dir)
        assertEquals(ThemeMode.DARK, store.current().theme)
        assertEquals(ROUTING_DEFAULTS, store.current().routing)
        assertTrue(store.routingUnread.value)
        store.update { it.copy(autoConnect = true) }
        store.flush()
        val after = File(dir, "settings.json").readText()
        assertTrue(after.contains("\"bad:x\""))
        assertTrue(after.contains("\"autoConnect\":true"))
        assertTrue(store.routingUnread.value) // not the person's change to the rules: still unread

        // The person's own change to the rules replaces the unreadable one.
        store.update { it.copy(routing = RoutingSettings(simple = SimpleRouting(sites = "example.com"))) }
        store.flush()
        val replaced = File(dir, "settings.json").readText()
        assertFalse(replaced.contains("\"bad:x\""))
        assertTrue(replaced.contains("\"sites\":[\"example.com\"]"))
        assertFalse(store.routingUnread.value)
    }

    @Test
    fun aHalfTypedLineKeepsTheRulesThatWereThere() {
        val store = SettingsStore(dir)
        val good = RoutingSettings(mode = RoutingMode.LISTS, through = RoutingList(listOf("suffix:a.com")))
        store.update { it.copy(routing = good) }
        store.flush()
        assertEquals(good, store.current().routing)

        store.update { it.copy(routing = it.routing.copy(through = RoutingList(listOf("e")))) }
        assertEquals(good, store.current().routing)
        store.flush()
        assertEquals(good, SettingsStore(dir).current().routing)

        store.update { it.copy(routing = it.routing.copy(through = RoutingList(listOf("example.com")))) }
        store.flush()
        assertEquals(listOf("example.com"), store.current().routing.through.sites)
    }

    @Test
    fun aNonRoutingChangeAppliesWhileTheLineIsHalfTyped() {
        val store = SettingsStore(dir)
        val good = RoutingSettings(mode = RoutingMode.LISTS, through = RoutingList(listOf("suffix:a.com")))
        store.update { it.copy(routing = good) }
        store.flush()

        store.update { it.copy(theme = ThemeMode.DARK, routing = it.routing.copy(through = RoutingList(listOf("e")))) }
        assertEquals(ThemeMode.DARK, store.current().theme)
        assertEquals(good, store.current().routing)
        store.flush()
        val reread = SettingsStore(dir).current()
        assertEquals(ThemeMode.DARK, reread.theme)
        assertEquals(good, reread.routing)
    }

    @Test
    fun aRejectedEditDoesNotMarkTheRoutingChanged() {
        val old = """{"theme":"dark","routing":{"final":"proxy","proxy":"bad:x","direct":"","block":""}}"""
        File(dir, "settings.json").writeText(old)
        val store = SettingsStore(dir)
        assertTrue(store.routingUnread.value)

        store.update { it.copy(routing = it.routing.copy(through = RoutingList(listOf("e")))) }
        store.flush()
        val after = File(dir, "settings.json").readText()
        assertTrue(after.contains("\"bad:x\""))
        assertTrue(store.routingUnread.value)
    }

    @Test
    fun readableRoutingIsNotMarkedUnread() {
        val store = SettingsStore(dir)
        assertFalse(store.routingUnread.value)
        store.update { it.copy(routing = RoutingSettings(simple = SimpleRouting(sites = "example.com"))) }
        store.flush()
        assertFalse(store.routingUnread.value)
    }
}
