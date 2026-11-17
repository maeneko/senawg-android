package org.maeneko.senawg.core.wallpaper

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The scrim's tone: follow the app theme, or force a light or dark one regardless of it. */
@Serializable
enum class DimTone {
    @SerialName("auto") AUTO,
    @SerialName("light") LIGHT,
    @SerialName("dark") DARK,
}

/**
 * The desktop's wallpaper state (`lib/wallpaper.ts`), the same fields. The picture is a file name in the app's own
 * store, not a data URL: a phone's gallery picture is megabytes, and the settings file is not the place for it.
 */
@Serializable
data class WallpaperState(
    /** The picture's file name under the wallpapers directory; null — no wallpaper, the brand background shows. */
    val img: String? = null,
    val blur: Int = 24,
    /** How strong the scrim over the picture is, 0…1. */
    val dim: Float = 0.5f,
    /** The surfaces' alpha over the picture — the user's surface-opacity setting, 0.2…1. */
    val fade: Float = 0.78f,
    /** The dim scrim's tone; [DimTone.AUTO] follows the theme's surface. */
    val tone: DimTone = DimTone.AUTO,
    /** The picture drains to grayscale while the tunnel is not up. */
    val grayOffline: Boolean = false,
    /** The user's framing of the picture: 1 is the plain cover, [WALLPAPER_MAX_SCALE] the deepest pinch. */
    val scale: Float = 1f,
    /** The pan inside the scaled picture, normalized to its slack on each axis, −1…1. */
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
) {
    val hasImage: Boolean get() = img != null
}

/** The cover's own overscan under the blur, and the reach of the user's position edit. */
const val WALLPAPER_BLUR_MAX = 60
const val WALLPAPER_MAX_SCALE = 4f
const val WALLPAPER_BASE_ZOOM = 1.12f

val WALLPAPER_DEFAULTS = WallpaperState()

/** Keeps what is valid and puts a default where it is not: the file may come from anywhere. */
fun WallpaperState.sanitized(): WallpaperState = copy(
    blur = blur.coerceIn(0, WALLPAPER_BLUR_MAX),
    dim = dim.coerceIn(0f, 1f),
    fade = fade.coerceIn(0.2f, 1f),
    scale = scale.coerceIn(1f, WALLPAPER_MAX_SCALE),
    offsetX = offsetX.coerceIn(-1f, 1f),
    offsetY = offsetY.coerceIn(-1f, 1f),
)
