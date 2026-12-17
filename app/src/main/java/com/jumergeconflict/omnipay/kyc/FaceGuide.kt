package com.jumergeconflict.omnipay.kyc

import com.jumergeconflict.omnipay.util.Lang
import kotlin.math.abs

/** One face in one camera frame. Positions and width are fractions of the (unmirrored) image. Null means the detector couldn't tell. */
data class FaceReading(
    val id: Int?,
    val x: Float,
    val y: Float,
    val width: Float,
    /** Degrees. Positive when the person turns to their own left. */
    val yaw: Float,
    val smile: Float?,
    /** How likely each eye is open. One eye alone flickers even in a still photo, so only both together mean anything. */
    val leftEye: Float?,
    val rightEye: Float?,
) {
    val eyesOpen get() = leftEye != null && rightEye != null && leftEye > 0.7f && rightEye > 0.7f
    val eyesShut get() = leftEye != null && rightEye != null && leftEye < 0.2f && rightEye < 0.2f
}

/** Open, shut, then open again. A photo can't do that. */
class BlinkWatch {
    private var stage = 0
    val seen get() = stage == 3
    fun onFrame(f: FaceReading) {
        if (when (stage) { 0, 2 -> f.eyesOpen; 1 -> f.eyesShut; else -> false }) stage++
    }
}

enum class Gesture(val bn: String, val en: String) {
    LEFT("মাথা ধীরে বাঁ দিকে ঘোরান", "Slowly turn your head to the left"),
    RIGHT("মাথা ধীরে ডান দিকে ঘোরান", "Slowly turn your head to the right"),
    SMILE("একটু হাসুন", "Smile"),
    BLINK("চোখ বন্ধ করে আবার খুলুন", "Close your eyes, then open them");

    fun seenIn(f: FaceReading) = when (this) {
        LEFT -> f.yaw > 25f
        RIGHT -> f.yaw < -25f
        SMILE -> (f.smile ?: 0f) > 0.75f
        BLINK -> false // takes several frames: see BlinkWatch
    }
}

/** Everything the face scan can say. Directions are for the phone, not the head, so they work without seeing the screen. */
data class FaceHint(val bn: String, val en: String) {
    fun text(lang: Lang) = lang.pick(bn, en)

    companion object {
        val NO_FACE = FaceHint("মুখ দেখা যাচ্ছে না। ফোনটা মুখের সোজা সামনে ধরুন।", "I can't see your face. Hold the phone straight in front of it.")
        val MANY = FaceHint("একাধিক মুখ দেখা যাচ্ছে। ক্যামেরার সামনে একা থাকুন।", "I can see more than one face. Please be alone in the picture.")
        val CLOSER = FaceHint("ফোনটা একটু কাছে আনুন।", "Bring the phone a little closer.")
        val FARTHER = FaceHint("ফোনটা একটু দূরে নিন।", "Move the phone a little further away.")
        val UP = FaceHint("ফোনটা একটু উপরে তুলুন।", "Move the phone up a little.")
        val DOWN = FaceHint("ফোনটা একটু নিচে নামান।", "Move the phone down a little.")
        val PHONE_LEFT = FaceHint("ফোনটা একটু আপনার বাঁ দিকে সরান।", "Move the phone a little to your left.")
        val PHONE_RIGHT = FaceHint("ফোনটা একটু আপনার ডান দিকে সরান।", "Move the phone a little to your right.")
        val STRAIGHT = FaceHint("এবার সোজা তাকান।", "Now face straight ahead.")
        val HOLD = FaceHint("ঠিক আছে, স্থির থাকুন।", "Good, hold still.")
        val DONE = FaceHint("ফেস স্ক্যান হয়ে গেছে।", "The face scan is done.")
        fun of(g: Gesture) = FaceHint("${g.bn}।", "${g.en}.")
    }
}

/**
 * Shows there is a live person rather than a photo: look straight, do two random gestures, look straight again, all as one tracked face.
 * There is no time limit, and any gesture can be swapped, because not everyone can do every one.
 * Also collects [owner], the description that face login compares with later. It does not compare the face with the NID photo.
 */
class FaceGuide(private val order: List<Gesture> = Gesture.entries.shuffled()) {
    private var next = 0
    private var gesturesDone = 0
    private var straight = false
    private var armed = false
    private var blink = BlinkWatch()
    private var held = 0
    private var missing = 0
    private var face: Int? = null

    private val looks = mutableListOf<FloatArray>()
    /** The face that did the whole scan. Null until [done]. */
    val owner get() = if (done && looks.isNotEmpty()) FaceMath.average(looks) else null

    var done = false
        private set
    val progress get() = if (done) 1f else (gesturesDone * 2 + if (straight) 1 else 0) / (GESTURES * 2 + 1f)
    /** The gesture being asked for right now, or null while the user is getting into position. */
    val asking get() = if (straight && !done) order[next % order.size] else null

    fun swap() { next++; armed = false; held = 0; blink = BlinkWatch() }

    fun onFrame(faces: List<FaceReading>, description: FloatArray? = null): FaceHint {
        if (done) return FaceHint.DONE
        if (faces.isEmpty()) {
            if (++missing > MAX_MISSING) restart()
            // One lost frame in the middle of a turn isn't worth interrupting the user for.
            return if (missing in 1..3 && straight) FaceHint.of(order[next % order.size]) else FaceHint.NO_FACE
        }
        if (faces.size > 1) { restart(); return FaceHint.MANY }
        missing = 0
        val f = faces.single()
        if (face != null && f.id != null && f.id != face) restart()
        if (f.id != null) face = f.id
        return if (straight) gesture(f) else position(f, description)
    }

    private fun position(f: FaceReading, description: FloatArray?): FaceHint {
        val problem = when {
            f.width < 0.25f -> FaceHint.CLOSER
            f.width > 0.8f -> FaceHint.FARTHER
            f.y < 0.28f -> FaceHint.UP
            f.y > 0.72f -> FaceHint.DOWN
            // The front camera faces the user, so the left of its picture is the user's right.
            f.x < 0.28f -> FaceHint.PHONE_RIGHT
            f.x > 0.72f -> FaceHint.PHONE_LEFT
            abs(f.yaw) > 12f -> FaceHint.STRAIGHT
            else -> null
        }
        if (problem != null) { held = 0; return problem }
        if (description != null) {
            if (looks.isNotEmpty() && FaceMath.similarity(looks.first(), description) < FaceMath.SAME_PERSON) restart() // someone else took over
            looks += description
        }
        if (++held < HOLD_FRAMES) return FaceHint.HOLD
        held = 0
        if (gesturesDone == GESTURES) { done = true; return FaceHint.DONE }
        straight = true
        armed = false
        blink = BlinkWatch()
        return FaceHint.of(order[next % order.size])
    }

    private fun gesture(f: FaceReading): FaceHint {
        val g = order[next % order.size]
        if (g == Gesture.BLINK) blink.onFrame(f)
        val seen = if (g == Gesture.BLINK) blink.seen else g.seenIn(f)
        if (!seen) { armed = true; held = 0 } // it has to start after we asked, so a photo of a smile doesn't count
        else if (armed && ++held >= if (g == Gesture.BLINK) 1 else 2) {
            gesturesDone++; next++; held = 0; straight = false
            return FaceHint.STRAIGHT
        }
        return FaceHint.of(g)
    }

    private fun restart() { gesturesDone = 0; straight = false; armed = false; held = 0; face = null; looks.clear() }

    private companion object { const val GESTURES = 2; const val HOLD_FRAMES = 4; const val MAX_MISSING = 12 }
}
