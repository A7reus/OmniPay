package com.jumergeconflict.omnipay.kyc

import kotlin.math.sqrt

/** Comparing the number lists made by [FaceMatcher]. */
object FaceMath {
    /** Two faces are the same person from here up. How it was chosen: docs/face-login.md. */
    const val SAME_PERSON = 0.6f

    fun normalize(v: FloatArray): FloatArray = sqrt(v.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f).let { n -> FloatArray(v.size) { v[it] / n } }

    fun average(faces: List<FloatArray>): FloatArray = normalize(FloatArray(faces.first().size) { i -> faces.sumOf { it[i].toDouble() }.toFloat() })

    /** 1 is identical, around 0 is unrelated. */
    fun similarity(a: FloatArray, b: FloatArray): Float = a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()
}

/**
 * Decides whether the person in front of the camera is the account's owner. Needs several matching frames of one tracked face,
 * plus a sign of life (a blink or a turn of the head), so holding up a photo isn't enough. A video of the owner could still fool it,
 * which is why this only opens the app: payments always ask for the phone's own fingerprint, face or PIN.
 */
class FaceCheck(private val owner: FloatArray) {
    enum class Verdict { LOOKING, NEEDS_MOVEMENT, MATCH, STRANGER }

    private var face: Int? = null
    private var matches = 0
    private var misses = 0
    private var blink = BlinkWatch()
    private var minYaw = Float.MAX_VALUE
    private var maxYaw = -Float.MAX_VALUE

    /** [description] is null when the face was turned too far to compare. */
    fun onFrame(faces: List<FaceReading>, description: FloatArray?): Verdict {
        val f = faces.singleOrNull() ?: return Verdict.LOOKING
        if (f.id != face) { face = f.id; matches = 0; blink = BlinkWatch(); minYaw = Float.MAX_VALUE; maxYaw = -Float.MAX_VALUE }
        if (description != null) { if (FaceMath.similarity(owner, description) >= FaceMath.SAME_PERSON) matches++ else misses++ }
        blink.onFrame(f)
        minYaw = minOf(minYaw, f.yaw); maxYaw = maxOf(maxYaw, f.yaw)
        val alive = blink.seen || maxYaw - minYaw > 18f // tilting a flat photo by 50 degrees moves the yaw by less than 4
        return when {
            matches >= MATCHES && alive -> Verdict.MATCH
            misses >= MISSES && matches < MATCHES -> Verdict.STRANGER
            matches >= MATCHES -> Verdict.NEEDS_MOVEMENT
            else -> Verdict.LOOKING
        }
    }

    private companion object { const val MATCHES = 3; const val MISSES = 12 }
}
