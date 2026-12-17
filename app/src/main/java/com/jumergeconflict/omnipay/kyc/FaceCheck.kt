package com.jumergeconflict.omnipay.kyc

import kotlin.math.sqrt

/** Comparing the number lists made by [FaceMatcher]. */
object FaceMath {
    /** Two faces are the same person from here up. How it was chosen: docs/identity.md. The server has the same limit in thresholds.yaml. */
    const val SAME_PERSON = 0.6f

    fun normalize(v: FloatArray): FloatArray = sqrt(v.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f).let { n -> FloatArray(v.size) { v[it] / n } }

    fun average(faces: List<FloatArray>): FloatArray = normalize(FloatArray(faces.first().size) { i -> faces.sumOf { it[i].toDouble() }.toFloat() })

    /** 1 is identical, around 0 is unrelated. */
    fun similarity(a: FloatArray, b: FloatArray): Float = a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()
}

/**
 * Collects several looks at one live face for the server to compare. A sign of life is needed (a blink or a turn of the head), so holding
 * up a photo isn't enough. A good video of the owner could still fool it.
 */
class LiveFace {
    enum class Step { LOOKING, NEEDS_MOVEMENT, READY }

    private var face: Int? = null
    private var blink = BlinkWatch()
    private var minYaw = Float.MAX_VALUE
    private var maxYaw = -Float.MAX_VALUE
    private val looks = ArrayDeque<FloatArray>()

    /** The latest looks. The first frames after a camera starts are often dark or blurred, so old ones are dropped. */
    val frames: List<FloatArray> get() = looks.toList()

    /** [description] is null when the face was turned too far to compare. */
    fun onFrame(faces: List<FaceReading>, description: FloatArray?): Step {
        val f = faces.singleOrNull() ?: return Step.LOOKING
        if (f.id != face) { restart(); face = f.id }
        if (description != null) { looks += description; if (looks.size > KEEP) looks.removeFirst() }
        blink.onFrame(f)
        minYaw = minOf(minYaw, f.yaw); maxYaw = maxOf(maxYaw, f.yaw)
        val alive = blink.seen || maxYaw - minYaw > 18f // tilting a flat photo by 50 degrees moves the yaw by less than 4
        return if (looks.size < ENOUGH) Step.LOOKING else if (alive) Step.READY else Step.NEEDS_MOVEMENT
    }

    fun restart() { face = null; looks.clear(); blink = BlinkWatch(); minYaw = Float.MAX_VALUE; maxYaw = -Float.MAX_VALUE }

    private companion object { const val ENOUGH = 5; const val KEEP = 8 }
}
