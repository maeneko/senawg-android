package org.maeneko.senawg.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import org.maeneko.senawg.core.qr.QrKeyAssembler
import org.maeneko.senawg.core.qr.QrProgress

private fun hasCamera(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/**
 * A full-screen camera that reads the key off a QR code: a `vpn://` or `sen://` link, a .conf, or Amnezia's long key
 * split over several codes (the pieces are collected in any order, with a counter). «Из фото» reads the same from
 * pictures instead. [onResult] gets the text to put in the key field.
 */
@Composable
fun QrScannerDialog(onResult: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val assembler = remember { QrKeyAssembler() }
    var granted by remember { mutableStateOf(hasCamera(ctx)) }
    var asked by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<QrProgress.Partial?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var finished by remember { mutableStateOf(false) }

    fun feed(codes: List<String>): Boolean {
        for (code in codes) {
            when (val p = assembler.add(code)) {
                is QrProgress.Done -> {
                    if (!finished) { finished = true; onResult(p.text) }
                    return true
                }
                is QrProgress.Partial -> { progress = p; note = null }
                QrProgress.Ignored -> Unit
            }
        }
        return false
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok; asked = true }
    val pictures = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) readQrPictures(ctx, uris) { codes -> if (!feed(codes) && !finished) note = "На фото нет ключа" }
    }
    DisposableEffect(Unit) {
        if (!granted) permission.launch(Manifest.permission.CAMERA)
        onDispose {}
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Box(Modifier.fillMaxSize()) {
                if (granted) CameraView(onCodes = { feed(it) })
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        SenIconButton(SenIcon.Close, "Закрыть", onClose, tint = Color.White)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (granted) {
                            Surface(Modifier.size(260.dp), shape = RoundedCornerShape(24.dp), color = Color.Transparent, border = BorderStroke(3.dp, Color.White.copy(alpha = 0.85f))) {}
                        } else if (asked) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Для сканирования нужен доступ к камере.", color = Color.White, textAlign = TextAlign.Center)
                                SenButton("Открыть настройки", {
                                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }, variant = BtnVariant.Tonal)
                            }
                        }
                    }
                    Text(
                        progress?.let { "Часть ${it.have} из ${it.total} — наведите на следующий код" } ?: note ?: "Наведите камеру на QR-код ключа",
                        color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 16.dp),
                    )
                    SenButton("Из фото", { pictures.launch("image/*") }, variant = BtnVariant.Tonal, icon = SenIcon.File, block = true)
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class) // androidx.annotation.OptIn: lint only takes this one for CameraX
@Composable
private fun CameraView(onCodes: (List<String>) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()) }
    val latest by androidx.compose.runtime.rememberUpdatedState(onCodes)
    val view = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(ctx)
        val bind = Runnable {
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            // A long key's codes are dense: the analysis wants a big picture, not the default 640x480.
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(android.util.Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null) { proxy.close(); return@setAnalyzer }
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes -> codes.mapNotNull { it.rawValue }.takeIf { it.isNotEmpty() }?.let { view.post { latest(it) } } }
                    .addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            runCatching { provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis) }
        }
        future.addListener(bind, ContextCompat.getMainExecutor(ctx))
        onDispose {
            runCatching { future.get().unbindAll() }
            executor.shutdown()
            scanner.close()
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}

/** Reads QR codes off pictures (a screenshot of the key, a saved photo); calls back with whatever they say. */
fun readQrPictures(ctx: Context, uris: List<Uri>, done: (List<String>) -> Unit) {
    val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
    val found = ArrayList<String>()
    var left = uris.size
    fun finish() { if (--left == 0) { scanner.close(); done(found) } }
    for (uri in uris) {
        val image = runCatching { InputImage.fromFilePath(ctx, uri) }.getOrNull()
        if (image == null) { finish(); continue }
        scanner.process(image)
            .addOnSuccessListener { codes -> codes.mapNotNullTo(found) { it.rawValue } }
            .addOnCompleteListener { finish() }
    }
}
