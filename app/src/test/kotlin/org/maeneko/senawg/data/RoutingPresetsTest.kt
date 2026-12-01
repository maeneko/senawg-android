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
    private lateinit var revisionMap: MutableMap<String, Int>

    @Before fun setUp() {
        dir = Files.createTempDirectory("senawg-presets").toFile()
        revisionMap = mutableMapOf()
    }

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

    private fun seed(store: RoutingProfilesStore, read: (String) -> String? = ::smallAsset, log: (String) -> Unit = {}) =
        seedRoutingPresets(
            store,
            read = read,
            revisions = { revisionMap },
            remember = { name, revision -> revisionMap[name] = revision },
            log = log,
        )

    @Test
    fun seedsThePresetWithoutPuttingItInForce() {
        val store = RoutingProfilesStore(dir)

        seed(store)

        assertEquals(ROUTING_PRESETS.first().revision, revisionMap["Россия"])
        val preset = store.find("Россия")
        assertNotNull(preset)
        assertEquals(listOf("suffix:example.com"), preset!!.routing.bypass.sites)
        assertEquals(listOf("org.telegram.messenger"), preset.routing.bypass.apps)
        assertNull(store.active())
        assertNull(RoutingProfilesStore(dir).active())
    }

    @Test
    fun aSetAtTheBuildsRevisionIsNotEvenRead() {
        val store = RoutingProfilesStore(dir)
        seed(store)
        val written = profilesFile.readText()
        var reads = 0

        seed(store, read = { reads += 1; smallAsset(it) })

        assertEquals(0, reads)
        assertEquals(written, profilesFile.readText())
    }

    @Test
    fun aSetFromAnOlderBuildIsRefreshedAndWhatWasThereIsKept() {
        val store = RoutingProfilesStore(dir)
        val older = RoutingSettings(
            mode = RoutingMode.LISTS,
            bypass = RoutingList(sites = listOf("suffix:old.example")),
        )
        assertTrue(store.save("Россия", older) is ProfileResult.Ok)
        revisionMap["Россия"] = 1

        seed(store)

        assertEquals(listOf("suffix:example.com"), store.find("Россия")!!.routing.bypass.sites)
        assertEquals(listOf("suffix:old.example"), store.find("Россия (прежняя)")!!.routing.bypass.sites)
        assertEquals(ROUTING_PRESETS.first().revision, revisionMap["Россия"])
    }

    @Test
    fun aPresetThePersonDeletedDoesNotComeBack() {
        val store = RoutingProfilesStore(dir)
        seed(store)
        assertTrue(store.delete("Россия") is ProfileResult.Ok)
        var reads = 0

        seed(store, read = { reads += 1; smallAsset(it) })

        assertNull(store.find("Россия"))
        assertTrue(store.current().isEmpty())
        assertEquals(0, reads)
    }

    @Test
    fun aBrokenAssetIsLoggedAndTriedAgainInTheNextBuild() {
        val store = RoutingProfilesStore(dir)
        val logged = mutableListOf<String>()

        seed(store, read = { "{это не json" }, log = { logged += it })

        assertTrue(store.current().isEmpty())
        assertTrue(revisionMap.isEmpty())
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
        assertEquals(167, routing.bypass.apps.size)
        assertEquals(RoutingMode.LISTS, routing.mode)
        // The number in the code is what makes a phone take the set again: it must match the file.
        assertEquals(ROUTING_PRESETS.first().revision, presetRevision(text))
    }
}
