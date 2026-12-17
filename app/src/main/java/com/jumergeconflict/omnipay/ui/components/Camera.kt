package com.jumergeconflict.omnipay.ui.components

import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/** One camera frame. Only valid until the task returned by the analyzer has finished. */
class Frame(private val proxy: ImageProxy, val image: InputImage) {
    private val turned = image.rotationDegrees % 180 != 0
    /** Size once upright. */
    val width = if (turned) image.height else image.width
    val height = if (turned) image.width else image.height
    /** 0..255 */
    val brightness by lazy { proxy.brightness() }
    /** Not upright yet: see [InputImage.getRotationDegrees]. */
    fun bitmap(): Bitmap = proxy.toBitmap()
}

/** On for whatever is behind the verify screen: that needs the camera for itself, and a phone can't run both. */
val LocalCameraPaused = compositionLocalOf { false }

/**
 * Live camera. [analyze] gets one frame at a time and returns the ML Kit task reading it. Frames are never saved.
 * [onUnavailable] is called when the phone has no usable camera.
 * [sharp] analyses larger frames, for small print. [round] lets the picture be clipped to a shape.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun CameraPreview(front: Boolean = false, torch: Boolean = false, sharp: Boolean = false, round: Boolean = false, onUnavailable: () -> Unit = {}, analyze: (Frame) -> Task<*>) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(analyze)
    val unavailable by rememberUpdatedState(onUnavailable)
    val view = remember { PreviewView(context).apply { if (round) implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var camera by remember { mutableStateOf<Camera?>(null) }

    val paused = LocalCameraPaused.current
    DisposableEffect(owner, front, paused) {
        if (paused) return@DisposableEffect onDispose { }
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            runCatching {
                val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .apply {
                        if (sharp) setResolutionSelector(
                            ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(android.util.Size(1600, 1200), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build(),
                        )
                    }.build()
                analysis.setAnalyzer(executor) { proxy ->
                    val image = proxy.image
                    if (image == null || disposed) return@setAnalyzer proxy.close()
                    runCatching { latest(Frame(proxy, InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees))) }
                        .onSuccess { task -> task.addOnCompleteListener { proxy.close() } }
                        .onFailure { proxy.close() } // the detector was closed while this frame was on its way
                }
                future.get().unbindAll()
                val lens = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                camera = future.get().bindToLifecycle(owner, lens, preview, analysis)
            }.onFailure { unavailable() }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            camera = null
            if (future.isDone) runCatching { future.get().unbindAll() }
            executor.shutdown()
        }
    }
    LaunchedEffect(camera, torch) { camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torch) }
    AndroidView({ view }, Modifier.fillMaxSize())
}

/** Average of a sparse sample of the luminance plane. */
private fun ImageProxy.brightness(): Int {
    val y = planes[0].buffer
    val step = (y.remaining() / 500).coerceAtLeast(1)
    var sum = 0L
    var n = 0
    for (i in y.position() until y.limit() step step) { sum += y.get(i).toInt() and 0xFF; n++ }
    return if (n == 0) 255 else (sum / n).toInt()
}

/** Dims everything except a rounded window. [width] is a share of the screen width, [aspect] is width / height. */
@Composable
fun ScanFrame(width: Float = 0.68f, aspect: Float = 1f, oval: Boolean = false, progress: Float = 0f) {
    val border = MaterialTheme.colorScheme.primaryContainer
    val done = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val w = minOf(size.width * width, size.height * width * aspect)
        val window = Size(w, w / aspect)
        val topLeft = Offset((size.width - window.width) / 2, (size.height - window.height) / 2)
        val radius = if (oval) CornerRadius(window.width / 2, window.height / 2) else CornerRadius(28.dp.toPx())
        drawRect(Color.Black.copy(alpha = 0.5f))
        drawRoundRect(Color.Transparent, topLeft, window, radius, blendMode = BlendMode.Clear)
        drawRoundRect(border, topLeft, window, radius, style = Stroke(4.dp.toPx()))
        if (progress > 0f) drawArc(done, -90f, 360f * progress, false, topLeft, window, style = Stroke(8.dp.toPx()))
    }
}
