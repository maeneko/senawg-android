package org.maeneko.senawg.data

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.maeneko.senawg.core.routing.BundleRead
import org.maeneko.senawg.core.routing.RoutingList
import org.maeneko.senawg.core.routing.RoutingMode
import org.maeneko.senawg.core.routing.RoutingSettings
import org.maeneko.senawg.core.routing.exportBundle
import org.maeneko.senawg.core.routing.readBundle

class RoutingPresetsTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("senawg-presets").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    private val profilesFile get() = File(dir, "routing-profiles.json")

    /** A small stand-in for the shipped file: the same shape, two rules instead of thousands. */
    private fun smallBundle() = exportBundle(
        RoutingSettings(
            mode = RoutingMode.LISTS,
            bypass = RoutingList(sites = listOf("suffix:example.com"), apps = listOf("org.telegram.messenger")),
        ),
        exportedAt = 0,
    )

    private fun smallAsset(path: String): String? =
        if (path == ROUTING_PRESETS.first().asset) smallBundle() else null

    @Test
    fun seedsThePresetWithoutPuttingItInForce() {
        val store = RoutingProfilesStore(dir)
        var marked = 0

        seedRoutingPresets(store, ::smallAsset, seeded = { false }, markSeeded = { marked += 1 }, log = {})

        assertEquals(1, marked)
        val preset = store.find("Россия")
        assertNotNull(preset)
        assertEquals(listOf("suffix:example.com"), preset!!.routing.bypass.sites)
        assertEquals(listOf("org.telegram.messenger"), preset.routing.bypass.apps)
        assertNull(store.active())
        assertNull(RoutingProfilesStore(dir).active())
    }

    @Test
    fun anAlreadySeededInstallIsLeftAloneAndNothingIsRead() {
        val store = RoutingProfilesStore(dir)
        seedRoutingPresets(store, ::smallAsset, seeded = { false }, markSeeded = {}, log = {})
        val written = profilesFile.readText()
        var reads = 0
        var marked = 0

        seedRoutingPresets(
            store,
            read = { reads += 1; smallAsset(it) },
            seeded = { true },
            markSeeded = { marked += 1 },
            log = {},
        )

        assertEquals(0, reads)
        assertEquals(0, marked)
        assertEquals(written, profilesFile.readText())
    }

    @Test
    fun aSetThePersonMadeWithTheSameNameIsNotOverwritten() {
        val store = RoutingProfilesStore(dir)
        val own = RoutingSettings(
            mode = RoutingMode.LISTS,
            bypass = RoutingList(sites = listOf("suffix:mine.example")),
        )
        assertTrue(store.save("Россия", own) is ProfileResult.Ok)
        val before = store.find("Россия")!!
        val written = profilesFile.readText()

        seedRoutingPresets(store, ::smallAsset, seeded = { false }, markSeeded = {}, log = {})

        assertEquals(before, store.find("Россия"))
        assertEquals(written, profilesFile.readText())
    }

    @Test
    fun aPresetThePersonDeletedDoesNotComeBack() {
        val store = RoutingProfilesStore(dir)
        seedRoutingPresets(store, ::smallAsset, seeded = { false }, markSeeded = {}, log = {})
        assertTrue(store.delete("Россия") is ProfileResult.Ok)

        seedRoutingPresets(store, ::smallAsset, seeded = { true }, markSeeded = {}, log = {})

        assertNull(store.find("Россия"))
        assertTrue(store.current().isEmpty())
    }

    @Test
    fun aBrokenAssetIsLoggedAndStillCountsAsSeeded() {
        val store = RoutingProfilesStore(dir)
        var marked = 0
        val logged = mutableListOf<String>()

        seedRoutingPresets(
            store,
            read = { "{это не json" },
            seeded = { false },
            markSeeded = { marked += 1 },
            log = { logged += it },
        )

        assertEquals(1, marked)
        assertTrue(store.current().isEmpty())
        assertEquals(1, logged.size)
        assertTrue(logged.single().contains("Россия"))
    }

    @Test
    fun theShippedAssetHoldsTheRussianSet() {
        val text = File("src/main/assets/routing/rossiya.json").readText()
        val bundle = readBundle(text)
        assertTrue(bundle is BundleRead.Ok)
        val routing = (bundle as BundleRead.Ok).routing
        assertEquals(1700, routing.bypass.sites.size)
        assertEquals(128, routing.bypass.apps.size)
        assertEquals(RoutingMode.LISTS, routing.mode)
    }
}
