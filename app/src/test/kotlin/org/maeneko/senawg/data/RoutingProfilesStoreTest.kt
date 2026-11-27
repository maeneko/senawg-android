package org.maeneko.senawg.data

import java.io.File
import java.nio.file.Files
import org.maeneko.senawg.core.routing.AdvancedRule
import org.maeneko.senawg.core.routing.BlockRouting
import org.maeneko.senawg.core.routing.Final
import org.maeneko.senawg.core.routing.RouteAction
import org.maeneko.senawg.core.routing.ROUTING_NAME
import org.maeneko.senawg.core.routing.RoutingList
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.SimpleKind
import org.maeneko.senawg.core.routing.SimpleRouting
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RoutingProfilesStoreTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("senawg-profiles").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private val file get() = File(dir, "routing-profiles.json")

    /** Every shape the file has to keep: comments, `simple.apps`, `processName:` lines and an advanced rule. */
    private fun sample() = RoutingSettings(
        mode = RoutingMode.LISTS,
        simple = SimpleRouting(
            SimpleKind.EXCEPT,
            sites = listOf("# мои сайты", "youtube.com"),
            apps = listOf("org.telegram.messenger"),
        ),
        through = RoutingList(sites = listOf("# через VPN", "suffix:youtube.com", "suffix:netflix.com"), apps = listOf("com.spotify.music")),
        bypass = RoutingList(sites = listOf("# напрямую", "suffix:ozon.ru")),
        block = BlockRouting(sites = listOf("# блок", "suffix:ads.example.com")),
        `final` = Final.PROXY,
        rules = listOf(
            AdvancedRule(
                "Программы",
                RouteAction.DIRECT,
                listOf("# свои", "processName:org.telegram.messenger", "suffix:example.com"),
            ),
        ),
    )

    @Test
    fun profilesRoundTripThroughTheFile() {
        val store = RoutingProfilesStore(dir)
        assertTrue(store.save("Домашний", sample()) is ProfileResult.Ok)
        val written = file.readText()
        assertTrue(written.contains("\"version\":1"))
        assertTrue(written.contains("\"# через VPN\""))
        assertTrue(written.contains("\"apps\":[\"org.telegram.messenger\"]"))
        assertTrue(written.contains("\"processName:org.telegram.messenger\""))

        val reread = RoutingProfilesStore(dir)
        assertEquals(1, reread.current().size)
        val saved = reread.current().single()
        assertEquals("Домашний", saved.name)
        assertEquals(sample(), saved.routing)
        // The set's name is the store's; the routing keeps the interface's fixed label.
        assertEquals(ROUTING_NAME, saved.routing.name)
        assertNull(reread.active())
    }

    @Test
    fun duplicateNameInAnotherCaseIsRefusedAndTheFileIsKept() {
        val store = RoutingProfilesStore(dir)
        assertTrue(store.save("Домашний", sample()) is ProfileResult.Ok)
        val written = file.readText()

        val result = store.save("  домашний ", sample().copy(through = RoutingList(listOf("other.example"))))
        assertTrue(result is ProfileResult.Err)
        assertEquals("Набор «домашний» уже есть", (result as ProfileResult.Err).message)
        assertEquals(1, store.current().size)
        assertEquals(written, file.readText())
    }

    @Test
    fun renameMovesTheActiveName() {
        val store = RoutingProfilesStore(dir)
        store.save("Домашний", sample())
        store.save("Работа", sample())
        assertTrue(store.setActive("Домашний") is ProfileResult.Ok)

        assertTrue(store.rename("Домашний", "Дом") is ProfileResult.Ok)
        assertEquals("Дом", store.active())
        assertEquals(listOf("Дом", "Работа"), store.current().map { it.name })

        val reread = RoutingProfilesStore(dir)
        assertEquals("Дом", reread.active())
        assertEquals(listOf("Дом", "Работа"), reread.current().map { it.name })
    }

    @Test
    fun deleteOfTheActiveSetClearsTheActiveName() {
        val store = RoutingProfilesStore(dir)
        store.save("Домашний", sample())
        store.save("Работа", sample())
        assertTrue(store.setActive("Домашний") is ProfileResult.Ok)

        assertTrue(store.delete("Домашний") is ProfileResult.Ok)
        assertNull(store.active())
        assertEquals(listOf("Работа"), store.current().map { it.name })

        val reread = RoutingProfilesStore(dir)
        assertNull(reread.active())
        assertEquals(listOf("Работа"), reread.current().map { it.name })
    }

    @Test
    fun brokenOrEmptyFileReadsAsNoProfiles() {
        file.writeText("{not json")
        assertTrue(RoutingProfilesStore(dir).current().isEmpty())
        assertNull(RoutingProfilesStore(dir).active())

        file.writeText("")
        assertTrue(RoutingProfilesStore(dir).current().isEmpty())

        file.writeText("[]")
        assertTrue(RoutingProfilesStore(dir).current().isEmpty())
    }

    @Test
    fun activeThatNamesNoSetIsDropped() {
        val store = RoutingProfilesStore(dir)
        store.save("Домашний", sample())
        file.writeText(file.readText().replace("\"active\":null", "\"active\":\"Нет\""))
        assertTrue(file.readText().contains("\"active\":\"Нет\""))

        val reread = RoutingProfilesStore(dir)
        assertNull(reread.active())
        assertEquals(listOf("Домашний"), reread.current().map { it.name })
    }

    @Test
    fun newerVersionReadsAsNoProfiles() {
        val store = RoutingProfilesStore(dir)
        store.save("Домашний", sample())
        file.writeText(file.readText().replace("\"version\":1", "\"version\":2"))

        val reread = RoutingProfilesStore(dir)
        assertTrue(reread.current().isEmpty())
        assertNull(reread.active())
    }

    @Test
    fun replaceWithTheSameNameUpdatesTheSetInPlace() {
        val store = RoutingProfilesStore(dir)
        store.save("Домашний", sample())
        store.save("Работа", sample())
        val before = store.find("Домашний")!!
        Thread.sleep(5)
        val updated = sample().copy(simple = SimpleRouting(SimpleKind.ONLY, sites = listOf("example.com")))

        assertTrue(store.replace("домашний", "Домашний", updated) is ProfileResult.Ok)
        val reread = RoutingProfilesStore(dir).current()
        assertEquals(listOf("Домашний", "Работа"), reread.map { it.name })
        assertEquals(updated, reread.first().routing)
        assertTrue(reread.first().savedAt > before.savedAt)
    }

    @Test
    fun replaceWithANewNameRenamesAndMovesTheActiveName() {
        val store = RoutingProfilesStore(dir)
        store.save("Домашний", sample())
        store.save("Работа", sample())
        assertTrue(store.setActive("Домашний") is ProfileResult.Ok)

        assertTrue(store.replace("Домашний", "Дом", sample()) is ProfileResult.Ok)
        assertEquals(listOf("Дом", "Работа"), store.current().map { it.name })
        assertEquals("Дом", store.active())

        val reread = RoutingProfilesStore(dir)
        assertEquals(listOf("Дом", "Работа"), reread.current().map { it.name })
        assertEquals("Дом", reread.active())
    }

    @Test
    fun replaceOntoAnotherSetsNameIsRefusedAndTheFileIsKept() {
        val store = RoutingProfilesStore(dir)
        store.save("Домашний", sample())
        store.save("Работа", sample())
        val written = file.readText()

        val result = store.replace("Домашний", "  работа ", sample())
        assertTrue(result is ProfileResult.Err)
        assertEquals(written, file.readText())
        assertEquals(listOf("Домашний", "Работа"), store.current().map { it.name })
    }

    @Test
    fun replaceOfAnUnknownSetIsRefused() {
        val store = RoutingProfilesStore(dir)
        store.save("Домашний", sample())
        val written = file.readText()

        val result = store.replace("Нет", "Дом", sample())
        assertTrue(result is ProfileResult.Err)
        assertEquals(written, file.readText())
        assertEquals(listOf("Домашний"), store.current().map { it.name })
    }

    @Test
    fun namesAreTrimmedAndLimited() {
        val store = RoutingProfilesStore(dir)
        assertTrue(store.save("", sample()) is ProfileResult.Err)
        assertTrue(store.save("   ", sample()) is ProfileResult.Err)
        assertTrue(store.save("я".repeat(MAX_PROFILE_NAME + 1), sample()) is ProfileResult.Err)
        assertTrue(store.save("  Работа  ", sample()) is ProfileResult.Ok)
        assertEquals(listOf("Работа"), store.current().map { it.name })
        assertNotNull(store.find("работа"))
        assertNull(store.find("домашний"))
    }
}
