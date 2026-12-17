package com.jumergeconflict.omnipay.kyc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Turns a face into 192 numbers that are close together for pictures of the same person (MobileFaceNet, run on the phone).
 * Not thread-safe: use one per camera.
 */
class FaceMatcher(context: Context) : Closeable {
    private val model = context.assets.openFd("mobile_face_net.tflite").use { fd ->
        Interpreter(FileInputStream(fd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength), Interpreter.Options().setNumThreads(2))
    }
    private val input = ByteBuffer.allocateDirect(2 * SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
    private val output = Array(2) { FloatArray(LENGTH) }
    private val pixels = IntArray(SIZE * SIZE)
    private val crop = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** [picture] as the sensor saw it; [rotation] turns it upright. [face] must come from a detector with landmarks on. Null if eyes or mouth weren't found. */
    fun describe(picture: Bitmap, rotation: Int, face: Face): FloatArray? {
        val points = LANDMARKS.map { face.getLandmark(it)?.position ?: return null }
        val toCrop = Matrix().apply {
            postRotate(rotation.toFloat())
            when (rotation) { // keep the upright picture's corner at 0,0, which is what the landmarks are measured from
                90 -> postTranslate(picture.height.toFloat(), 0f)
                180 -> postTranslate(picture.width.toFloat(), picture.height.toFloat())
                270 -> postTranslate(0f, picture.width.toFloat())
            }
            postConcat(align(points))
        }
        crop.eraseColor(0)
        Canvas(crop).drawBitmap(picture, toCrop, paint)
        crop.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        // The model takes two pictures. Giving it the face and its mirror image, then averaging, is steadier than one alone.
        input.rewind()
        for (mirrored in listOf(false, true)) for (y in 0 until SIZE) for (x in 0 until SIZE) {
            val p = pixels[y * SIZE + if (mirrored) SIZE - 1 - x else x]
            for (shift in intArrayOf(16, 8, 0)) input.putFloat(((p shr shift and 0xFF) - 127.5f) / 128f)
        }
        input.rewind()
        model.run(input, output)
        return FaceMath.average(output.map { FaceMath.normalize(it) })
    }

    override fun close() = model.close()

    companion object {
        private const val SIZE = 112
        const val LENGTH = 192


        /** ML Kit's "left" is the left of the picture, whatever its documentation says. Swapping these makes everyone look alike to the model. */
        private val LANDMARKS = listOf(FaceLandmark.LEFT_EYE, FaceLandmark.RIGHT_EYE, FaceLandmark.MOUTH_LEFT, FaceLandmark.MOUTH_RIGHT)
        /** Where those belong in the crop the model was trained on. */
        private val TARGET = listOf(PointF(38.29f, 51.70f), PointF(73.53f, 51.50f), PointF(41.55f, 92.37f), PointF(70.73f, 92.20f))

        /** Best-fitting rotation, scale and shift from [from] to [TARGET]. */
        private fun align(from: List<PointF>): Matrix {
            val n = from.size
            val fx = from.map { it.x }.average(); val fy = from.map { it.y }.average()
            val tx = TARGET.map { it.x }.average(); val ty = TARGET.map { it.y }.average()
            var a = 0.0; var b = 0.0; var size = 0.0
            for (i in 0 until n) {
                val x = from[i].x - fx; val y = from[i].y - fy; val u = TARGET[i].x - tx; val v = TARGET[i].y - ty
                a += x * u + y * v; b += x * v - y * u; size += x * x + y * y
            }
            a /= size; b /= size
            return Matrix().apply { setValues(floatArrayOf(a.toFloat(), -b.toFloat(), (tx - a * fx + b * fy).toFloat(), b.toFloat(), a.toFloat(), (ty - b * fx - a * fy).toFloat(), 0f, 0f, 1f)) }
        }
    }
}
