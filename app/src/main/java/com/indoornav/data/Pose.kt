package com.indoornav.data

import kotlin.math.hypot

/**
 * A single ARCore camera pose sample in ARCore's world coordinate space
 * (meters, right-handed: X right, Y up, Z towards user).
 *
 * For horizontal floor-plan tracking, we extract the horizontal position (X, Z)
 * and horizontal forward heading direction, ignoring vertical (Y) displacement.
 */
data class Pose(
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
    val qx: Float = 0f,
    val qy: Float = 0f,
    val qz: Float = 0f,
    val qw: Float = 1f,
    val timestamp: Long = System.currentTimeMillis()
) {
    /**
     * Calculates the unit vector pointing in the camera's forward direction
     * projected onto the horizontal floor plane (X-Z plane).
     *
     * In ARCore camera space, forward is -Z. Rotating (0, 0, -1) by quaternion (qx, qy, qz, qw)
     * gives the forward vector in ARCore world coordinates:
     *   vx = -2 * (qx * qz + qw * qy)
     *   vz = -(1 - 2 * (qx^2 + qy^2))
     *
     * We discard the vertical component vy and normalize on the horizontal plane.
     */
    fun horizontalForward(): Vector2D {
        val vx = -2f * (qx * qz + qw * qy)
        val vz = -(1f - 2f * (qx * qx + qy * qy))
        val len = hypot(vx, vz)
        return if (len > 1e-4f) {
            Vector2D(vx / len, vz / len)
        } else {
            // Fallback to yaw if quaternion horizontal projection is degenerate
            Vector2D(-kotlin.math.sin(yaw), -kotlin.math.cos(yaw)).normalized()
        }
    }

    /**
     * Horizontal position on the floor plane.
     */
    fun horizontalPosition(): Vector2D = Vector2D(x, z)
}
