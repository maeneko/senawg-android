package org.maeneko.senawg.core.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperTest {
    @Test
    fun sanitizeClampsEveryField() {
        val wild = WallpaperState(blur = 99, dim = -1f, fade = 2f, scale = 9f, offsetX = 5f, offsetY = -5f).sanitized()
        assertEquals(WALLPAPER_BLUR_MAX, wild.blur)
        assertEquals(0f, wild.dim, 0f)
        assertEquals(1f, wild.fade, 0f)
        assertEquals(WALLPAPER_MAX_SCALE, wild.scale, 0f)
        assertEquals(1f, wild.offsetX, 0f)
        assertEquals(-1f, wild.offsetY, 0f)
        val low = WallpaperState(blur = -4, fade = 0f).sanitized()
        assertEquals(0, low.blur)
        assertEquals(0.2f, low.fade, 0f)
        assertEquals(WallpaperState(), WALLPAPER_DEFAULTS.sanitized())
    }

    @Test
    fun aSaturatedPictureGivesASeedOfItsHue() {
        val red = IntArray(64) { 0xFFFF0000.toInt() }
        val palette = paletteFromPixels(red)
        val seeds = palette.seeds
        assertTrue("seeds", seeds != null && seeds.isNotEmpty())
        assertEquals(15f, seeds!![0].h, 0.01f)
        assertTrue("saturation ${seeds[0].s}", seeds[0].s in 0.62f..0.85f)
        assertEquals(0.2126f, palette.lum, 0.01f)
    }

    @Test
    fun aGreyPictureHasNoSeeds() {
        val grey = IntArray(64) { 0xFF808080.toInt() }
        assertNull(paletteFromPixels(grey).seeds)
    }

    @Test
    fun accentsAreOpaqueAndFollowTheScheme() {
        val seeds = listOf(Seed(15f, 0.8f), Seed(200f, 0.7f), Seed(120f, 0.7f))
        val light = accentTokens(seeds, dark = false)
        val dark = accentTokens(seeds, dark = true)
        assertNotEquals(light.primary, dark.primary)
        listOf(light, dark).forEach { c ->
            listOf(c.primary, c.onPrimary, c.primaryContainer, c.onPrimaryContainer, c.accentIcon).forEach {
                assertEquals(0xFF, (it ushr 24) and 0xFF)
            }
        }
    }

    @Test
    fun aDarkBackdropWantsLightText() {
        assertTrue(backdropTooDark(lum = 0.1f, dim = 0f, scrimLum = 0.5f))
        assertTrue(!backdropTooDark(lum = 0.9f, dim = 0f, scrimLum = 0.5f))
        // A dark scrim at full strength makes even a bright picture a dark backdrop.
        assertTrue(backdropTooDark(lum = 0.9f, dim = 1f, scrimLum = 0f))
    }
}
