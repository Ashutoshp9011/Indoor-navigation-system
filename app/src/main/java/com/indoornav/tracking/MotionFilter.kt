package com.indoornav.tracking

import com.indoornav.data.Pose
import kotlin.math.sqrt

/**
 * Turns dozens of noisy per-frame poses into a sparse set of real
 * "movement events". Three separate defenses, all needed in practice:
 *
 * 1. Distance threshold — filters ordinary stationary jitter (a few mm/frame).
 * 2. Consecutive-sample hysteresis — a single frame can jump several cm
 *    on its own if ARCore briefly relocalizes; requiring the displacement
 *    to hold for a couple of frames rejects that one-off spike without
 *    rejecting a real step (which keeps growing frame over frame).
 * 3. Minimum time between recorded points — a hard floor so genuine but
 *    rapid jitter (e.g. natural arm sway while turning in place) can't
 *    spam points even if it clears the distance threshold.
 *
 * Turning in place *will* move the camera a little even with zero
 * intentional walking — the phone is out at arm's length, not pinned to
 * the rotation axis, so some x/z displacement during a turn is real
 * physical motion, not a bug in pose extraction. These three checks
 * exist specifically to keep that from registering as trajectory nodes.
 */
class MotionFilter(
    private val minMovementMeters: Float = DEFAULT_MIN_MOVEMENT_METERS,
    private val minTimeBetweenPointsMs: Long = DEFAULT_MIN_TIME_BETWEEN_POINTS_MS
) {
    private var lastRecorded: Pose? = null
    private var consecutiveOverThreshold = 0

    /** Returns the pose if it should become a new trajectory point, else null. */
    fun accept(current: Pose): Pose? {
        val previous = lastRecorded ?: run {
            lastRecorded = current
            return current
        }

        val dx = current.x - previous.x
        val dz = current.z - previous.z
        val movement = sqrt(dx * dx + dz * dz)

        if (movement <= minMovementMeters) {
            consecutiveOverThreshold = 0
            return null
        }

        consecutiveOverThreshold++
        if (consecutiveOverThreshold < REQUIRED_CONSECUTIVE_SAMPLES) return null

        if (current.timestamp - previous.timestamp < minTimeBetweenPointsMs) return null

        consecutiveOverThreshold = 0
        lastRecorded = current
        return current
    }

    fun reset() {
        lastRecorded = null
        consecutiveOverThreshold = 0
    }

    companion object {
        // Raised from 0.15f: on-device testing showed 0.15m tripped on
        // arm-sway during in-place turns, not just real steps. Recalibrate
        // per README.md if your device/grip differs.
        const val DEFAULT_MIN_MOVEMENT_METERS = 0.25f
        const val DEFAULT_MIN_TIME_BETWEEN_POINTS_MS = 250L
        const val REQUIRED_CONSECUTIVE_SAMPLES = 2
    }
}
