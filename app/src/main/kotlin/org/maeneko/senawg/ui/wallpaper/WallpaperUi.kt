package org.maeneko.senawg.ui.wallpaper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.blur
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maeneko.senawg.core.wallpaper.DimTone
import org.maeneko.senawg.core.wallpaper.Palette
import org.maeneko.senawg.core.wallpaper.WALLPAPER_BASE_ZOOM
import org.maeneko.senawg.core.wallpaper.WallpaperState
import org.maeneko.senawg.core.wallpaper.paletteFromPixels
import org.maeneko.senawg.ui.theme.SenMotion
/** The picture itself, decoded once per file, off the main thread. */
@Composable
fun rememberWallpaperBitmap(file: File?): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, file?.path) {
        value = if (file == null || !file.exists()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    return bitmap
}

/** The picture's seed hues and mean luminance, counted on a small copy off the main thread. */
@Composable
fun rememberWallpaperPalette(bitmap: ImageBitmap?): Palette? {
    val palette by produceState<Palette?>(initialValue = null, bitmap) {
        value = if (bitmap == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val src = bitmap.asAndroidBitmap()
                    val k = minOf(1f, 192f / maxOf(src.width, src.height))
                    val w = maxOf(1, (src.width * k).toInt())
                    val h = maxOf(1, (src.height * k).toInt())
                    val small = Bitmap.createScaledBitmap(src, w, h, true)
                    val px = IntArray(w * h)
                    small.getPixels(px, 0, w, 0, 0, w, h)
                    if (small !== src) small.recycle()
                    paletteFromPixels(px)
                }.getOrNull()
            }
        }
    }
    return palette
}

/**
 * The wallpaper layer behind the whole interface: the picture (cover, framed by the user), blurred, then a scrim of the
 * chosen tone at the chosen strength, and grayscale while the tunnel is down when asked for.
 */
@Composable
fun WallpaperLayer(state: WallpaperState, bitmap: ImageBitmap?, online: Boolean, modifier: Modifier = Modifier) {
    if (bitmap == null || !state.hasImage) return
    val gray = state.grayOffline && !online
    val zoom = WALLPAPER_BASE_ZOOM * state.scale
    // The scrim's tone: the live surface, or a pinned light/dark one.
    val tone = when (state.tone) {
        DimTone.LIGHT -> Color(0xFFFDFAF6)
        DimTone.DARK -> Color(0xFF14110D)
        DimTone.AUTO -> MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // A new picture fades in over the old one instead of snapping in, while the framing carries over.
        Crossfade(bitmap, animationSpec = tween(SenMotion.Long1, easing = SenMotion.Emphasized), label = "wallpaper") { pic ->
            Image(
                bitmap = pic,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = if (gray) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = zoom,
                        scaleY = zoom,
                        translationX = state.offsetX * (w * (zoom - 1f) / 2f),
                        translationY = state.offsetY * (h * (zoom - 1f) / 2f),
                    )
                    .then(if (state.blur > 0) Modifier.blur(state.blur.dp) else Modifier),
            )
        }
        if (state.dim > 0f) Box(Modifier.fillMaxSize().background(tone.copy(alpha = state.dim)))
    }
}
