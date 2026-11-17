package org.maeneko.senawg.core.wallpaper

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** A seed hue taken from the picture: [h] in 0…360, [s] as a fraction 0…1. */
data class Seed(val h: Float, val s: Float)

/** What the palette pass hands the theme: the picture's seed hues (null when it has no colour) and its mean luminance. */
data class Palette(
    val seeds: List<Seed>?,
    /** The picture's mean relative luminance (linear, as Compose's Color.luminance), 0…1. */
    val lum: Float,
)

/** WCAG relative luminance: sRGB channels linearized first. */
fun relativeLuminance(r: Float, g: Float, b: Float): Float {
    fun lin(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
}

/**
 * Monet-mini: Chumpy's `WallpaperPalette.kt`, line for line from the desktop's `lib/wallpaper.ts`. The caller has
 * already downscaled the picture; this only counts. Grays and near-black/white stay out of the vote; the vote is the
 * saturation itself, and the three loudest families (their neighbours silenced) become the seeds.
 */
fun paletteFromPixels(pixels: IntArray): Palette {
    val bins = FloatArray(12)
    val voters = FloatArray(12)
    val saturationSum = FloatArray(12)
    var lumSum = 0f
    var lumN = 0
    for (px in pixels) {
        if (((px ushr 24) and 0xFF) == 0) continue
        val r = ((px shr 16) and 0xFF) / 255f
        val g = ((px shr 8) and 0xFF) / 255f
        val b = (px and 0xFF) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        val l = (mx + mn) / 2f
        lumSum += relativeLuminance(r, g, b)
        lumN++
        val denom = (1f - abs(2f * l - 1f)).let { if (it == 0f) 1f else it }
        val s = if (d <= 0f) 0f else d / denom
        if (s < 0.15f || l < 0.15f || l > 0.85f) continue
        val h = if (d == 0f) 0f
        else if (mx == r) ((((g - b) / d) % 6f) + 6f) % 6f
        else if (mx == g) (b - r) / d + 2f
        else (r - g) / d + 4f
        val hue = (h * 60f + 360f) % 360f
        val bin = min(11, (hue / 30f).toInt())
        bins[bin] += s
        saturationSum[bin] += s
        voters[bin] += 1f
    }
    val w = bins.copyOf()
    val seeds = ArrayList<Seed>(3)
    repeat(3) {
        var best = -1
        for (i in 0..11) if (best < 0 || w[i] > w[best]) best = i
        if (best < 0 || w[best] <= 0f) return@repeat
        val sat = if (voters[best] > 0f) saturationSum[best] / voters[best] else 0.6f
        seeds += Seed(best * 30f + 15f, min(0.85f, max(0.62f, sat)))
        w[(best + 11) % 12] = 0f
        w[(best + 1) % 12] = 0f
        w[best] = 0f
    }
    return Palette(seeds.ifEmpty { null }, if (lumN > 0) lumSum / lumN else 0.5f)
}

/** HSL (h 0–360, s/l 0–1) to sRGB 0–1, for the contrast guard and the accents. */
private fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = l - c / 2f
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return floatArrayOf(r + m, g + m, b + m)
}

private fun FloatArray.toArgb(): Int {
    fun ch(v: Float) = (min(1f, max(0f, v)) * 255f + 0.5f).toInt()
    return (0xFF shl 24) or (ch(this[0]) shl 16) or (ch(this[1]) shl 8) or ch(this[2])
}

/** The light scheme's primary at the vividest lightness white text still reads on; the dark scheme's stays the fixed light tone its on-primary pairs with. */
private fun primaryColor(seed: Seed, dark: Boolean): Int {
    if (dark) return hslToRgb(seed.h, seed.s, 0.72f).toArgb()
    var lo = 0.20f
    var hi = 0.55f
    repeat(24) {
        val mid = (lo + hi) / 2f
        val rgb = hslToRgb(seed.h, seed.s, mid)
        if (relativeLuminance(rgb[0], rgb[1], rgb[2]) > 0.16f) hi = mid else lo = mid
    }
    return hslToRgb(seed.h, seed.s, lo).toArgb()
}

/** The accent roles the theme takes from the seeds, mapped for the current scheme (light/dark). */
data class WallpaperColors(
    val primary: Int, val onPrimary: Int,
    val primaryContainer: Int, val onPrimaryContainer: Int,
    val secondaryContainer: Int, val onSecondaryContainer: Int,
    val tertiaryContainer: Int, val onTertiaryContainer: Int,
    val accentIcon: Int,
)

/** The accent tokens from the seeds, mapped for the current scheme. */
fun accentTokens(seeds: List<Seed>, dark: Boolean): WallpaperColors {
    val s1 = seeds[0]
    val s2 = seeds.getOrElse(1) { s1 }
    val s3 = seeds.getOrElse(2) { s1 }
    fun accent(o: Seed, l: Float, sOverride: Float = o.s): Int = hslToRgb(o.h, sOverride, l).toArgb()
    return WallpaperColors(
        primary = primaryColor(s1, dark),
        onPrimary = if (dark) accent(s1, 0.16f) else 0xFFFFFFFF.toInt(),
        accentIcon = accent(s1, if (dark) 0.76f else 0.42f),
        primaryContainer = accent(s1, if (dark) 0.27f else 0.90f),
        onPrimaryContainer = accent(s1, if (dark) 0.88f else 0.14f),
        secondaryContainer = accent(s2, if (dark) 0.20f else 0.92f),
        onSecondaryContainer = accent(s2, if (dark) 0.88f else 0.14f, s2.s * 0.8f),
        tertiaryContainer = accent(s3, if (dark) 0.24f else 0.90f),
        onTertiaryContainer = accent(s3, if (dark) 0.86f else 0.14f),
    )
}

/** The luminance of an opaque ARGB colour, for the backdrop test. */
fun colorLuminance(argb: Int): Float = relativeLuminance(
    ((argb shr 16) and 0xFF) / 255f,
    ((argb shr 8) and 0xFF) / 255f,
    (argb and 0xFF) / 255f,
)

/**
 * Chumpy's backdropTooDark, mirrored: the picture and the scrim composed at the setting's alpha, tested against the
 * midpoint. True means the backdrop is dark enough for the light text — bare text then takes the dark scheme's roles.
 */
fun backdropTooDark(lum: Float, dim: Float, scrimLum: Float): Boolean =
    (1f - dim) * lum + dim * scrimLum < 0.5f
