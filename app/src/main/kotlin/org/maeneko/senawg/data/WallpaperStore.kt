package org.maeneko.senawg.data

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maeneko.senawg.core.wallpaper.WALLPAPER_DEFAULTS
import org.maeneko.senawg.core.wallpaper.WallpaperState
import org.maeneko.senawg.core.wallpaper.sanitized

/**
 * The wallpaper: its state in `wallpaper.json` and its picture as one JPEG in `wallpapers/`. Only one picture is kept
 * at a time; importing a new one drops the last, and its name travels in the state so the screen reloads at once.
 */
class WallpaperStore(private val app: Application) {
    private val dir = File(app.filesDir, "wallpapers").apply { mkdirs() }
    private val file = JsonFile(File(app.filesDir, "wallpaper.json"), WallpaperState.serializer()) { WALLPAPER_DEFAULTS }
    private val _state = MutableStateFlow(file.read().sanitized())
    val flow: StateFlow<WallpaperState> = _state

    // Blur, tone and framing are dragged: the picture follows the finger at once, the file a beat after the gesture.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = MutableStateFlow<WallpaperState?>(null)

    init {
        scope.launch { pending.filterNotNull().collectLatest { delay(WRITE_DELAY_MS); file.write(it) } }
    }

    fun current(): WallpaperState = _state.value

    fun update(change: (WallpaperState) -> WallpaperState) {
        val next = change(_state.value).sanitized()
        _state.value = next
        pending.value = next
    }

    fun image(name: String): File = File(dir, name)

    /** Takes a picture from the gallery: read, turned upright, downscaled to 1600 px, saved as a plain JPEG. */
    suspend fun importUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val bitmap = runCatching { decode(uri) }.getOrNull() ?: return@withContext false
        val name = "wall-${System.currentTimeMillis()}.jpg"
        val out = File(dir, name)
        val saved = runCatching { out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) } }.isSuccess
        if (!saved) {
            out.delete()
            return@withContext false
        }
        val old = _state.value.img
        update { it.copy(img = name) }
        // The name must be on disk before the old picture goes: a crash in between would leave the state pointing at nothing.
        file.write(_state.value)
        if (old != null && old != name) File(dir, old).delete()
        true
    }

    /** «Убрать обои»: the picture goes, the state returns to the brand background. */
    fun clearImage() {
        val old = _state.value.img
        update { it.copy(img = null) }
        file.write(_state.value)
        if (old != null) File(dir, old).delete()
    }

    private fun decode(uri: Uri): Bitmap {
        val resolver = app.contentResolver
        // Bounds first, so a big camera picture is not decoded at full size just to be shrunk.
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        val sample = sampleSize(opts.outWidth, opts.outHeight)
        val opts2 = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts2) }
            ?: error("picture")
        val upright = orient(uri, raw)
        return downscale(upright, 1600)
    }

    private fun sampleSize(w: Int, h: Int): Int {
        var sample = 1
        var longest = maxOf(w, h)
        while (longest / 2 >= 1600) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    private fun orient(uri: Uri, src: Bitmap): Bitmap {
        val degrees = runCatching {
            val exif = app.contentResolver.openInputStream(uri)?.use { ExifInterface(it) } ?: return@runCatching 0
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
        if (degrees == 0) return src
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        val turned = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (turned != src) src.recycle()
        return turned
    }

    private fun downscale(src: Bitmap, max: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= max) return src
        val k = max.toFloat() / longest
        val out = Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true)
        if (out != src) src.recycle()
        return out
    }
}
