package com.jumergeconflict.omnipay.ui.screens.auth

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.kyc.FaceCheck
import com.jumergeconflict.omnipay.kyc.FaceMatcher
import com.jumergeconflict.omnipay.kyc.FaceReading
import com.jumergeconflict.omnipay.ui.components.CameraPreview
import com.jumergeconflict.omnipay.ui.components.Frame
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.theme.WordmarkStyle
import com.jumergeconflict.omnipay.ui.theme.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

/**
 * Recognises the owner without showing a lock screen: just the logo while the camera looks. Gives up quickly when there is nobody to see,
 * so people who can't or don't want to use their face reach the fingerprint and PIN prompt without doing anything.
 */
@Composable
fun FaceLogin(c: AppContainer, onMatch: () -> Unit, onGiveUp: () -> Unit) {
    val scope = rememberCoroutineScope()
    val reader = rememberFaceReader()
    val matched by rememberUpdatedState(onMatch)
    val gaveUp by rememberUpdatedState(onGiveUp)
    var check by remember { mutableStateOf<FaceCheck?>(null) }
    var over by remember { mutableStateOf(false) }
    var seen by remember { mutableStateOf(false) }
    var needsMovement by remember { mutableStateOf(false) }
    fun finish(then: () -> Unit) { if (!over) { over = true; then() } }

    LaunchedEffect(Unit) { c.faces.load()?.let { check = FaceCheck(it) } ?: finish(gaveUp) }
    LaunchedEffect(check) {
        if (check == null) return@LaunchedEffect
        delay(NOBODY_MS)
        if (!seen) finish(gaveUp)
        delay(TOTAL_MS - NOBODY_MS)
        finish(gaveUp)
    }

    val move = tr("পলক ফেলুন, বা মাথা একটু ঘোরান।", "Blink, or turn your head a little.")
    if (needsMovement) SpokenHint(c, move, wait = 1_200)
    Box(Modifier.fillMaxSize().systemBarsPadding()) {
        check?.let { active ->
            CameraPreview(front = true, visible = false, onUnavailable = { finish(gaveUp) }) { frame ->
                reader.read(frame).addOnSuccessListener { s ->
                    if (over) return@addOnSuccessListener
                    if (s.faces.isNotEmpty()) seen = true
                    when (active.onFrame(s.faces, s.description)) {
                        FaceCheck.Verdict.MATCH -> finish(matched)
                        FaceCheck.Verdict.STRANGER -> finish { scope.launch { c.faces.refused(); gaveUp() } }
                        FaceCheck.Verdict.NEEDS_MOVEMENT -> needsMovement = true
                        FaceCheck.Verdict.LOOKING -> needsMovement = false
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.Center).padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Mascot(160.dp)
            Text("OmniPay", style = WordmarkStyle, color = MaterialTheme.colorScheme.primary)
            Text(
                if (needsMovement) move else tr("আপনাকে চিনছি…", "Recognising you…"), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton({ finish(gaveUp) }, Modifier.align(Alignment.BottomCenter).padding(32.dp)) { Text(tr("ফিঙ্গারপ্রিন্ট বা PIN দিয়ে খুলুন", "Use fingerprint or PIN")) }
    }
}

private const val NOBODY_MS = 4_000L
private const val TOTAL_MS = 12_000L
