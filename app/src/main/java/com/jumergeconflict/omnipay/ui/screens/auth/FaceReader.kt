package com.jumergeconflict.omnipay.ui.screens.auth

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.jumergeconflict.omnipay.kyc.FaceMatcher
import com.jumergeconflict.omnipay.kyc.FaceReading
import com.jumergeconflict.omnipay.ui.components.Frame
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs

fun cameraAllowed(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** Finds faces and describes the one facing the camera, off the main thread. */
class FaceReader(context: Context) {
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder().setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.15f).enableTracking().build(),
    )
    /** Drops work that arrives after [close]: ML Kit reports cancelled frames late. */
    private val worker = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, LinkedBlockingQueue(), ThreadPoolExecutor.DiscardPolicy())
    private val matcher by lazy { FaceMatcher(context) }

    class Seen(val faces: List<FaceReading>, val description: FloatArray?)

    fun read(frame: Frame): Task<Seen> = detector.process(frame.image).continueWith(worker) { task ->
        val faces = task.result
        val one = faces.singleOrNull()?.takeIf { abs(it.headEulerAngleY) < 15f }
        Seen(faces.map { it.reading(frame.width, frame.height) }, one?.let { matcher.describe(frame.bitmap(), frame.image.rotationDegrees, it) })
    }

    fun close() {
        detector.close()
        worker.execute { matcher.close() } // after any frame still being described
        worker.shutdown()
    }

    private fun Face.reading(w: Int, h: Int) = FaceReading(
        trackingId, boundingBox.exactCenterX() / w, boundingBox.exactCenterY() / h, boundingBox.width() / w.toFloat(), headEulerAngleY, smilingProbability,
        leftEyeOpenProbability, rightEyeOpenProbability,
    )
}

@Composable
fun rememberFaceReader(): FaceReader {
    val context = LocalContext.current
    val reader = remember { FaceReader(context.applicationContext) }
    DisposableEffect(Unit) { onDispose { reader.close() } }
    return reader
}

/** Front cameras have no flash, so in the dark the screen itself lights the face. */
@Composable
fun LightTheFace(on: Boolean) {
    val window = LocalActivity.current?.window ?: return
    if (on) DisposableEffect(window) {
        fun set(level: Float) { window.attributes = window.attributes.apply { screenBrightness = level } }
        set(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
        onDispose { set(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
}
