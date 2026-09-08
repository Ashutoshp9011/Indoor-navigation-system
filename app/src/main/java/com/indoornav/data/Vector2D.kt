package com.indoornav.data

import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Represents a 2D vector on the horizontal floor plane (X, Z).
 */
data class Vector2D(
    val x: Float,
    val z: Float
) {
    val length: Float
        get() = hypot(x, z)

    val lengthSquared: Float
        get() = x * x + z * z

    /**
     * Returns a normalized unit vector, or (0, 1) if length is close to zero.
     */
    fun normalized(): Vector2D {
        val len = length
        return if (len > 1e-5f) {
            Vector2D(x / len, z / len)
        } else {
            Vector2D(0f, 1f)
        }
    }

    /**
     * Dot product between this vector and another.
     */
    fun dot(other: Vector2D): Float = x * other.x + z * other.z

    /**
     * Cross product scalar in 2D (this.x * other.z - this.z * other.x).
     */
    fun cross(other: Vector2D): Float = x * other.z - z * other.x

    /**
     * Returns the angle in radians in the range [-PI, PI].
     */
    fun angleRadians(): Float = atan2(x, z)

    operator fun plus(other: Vector2D): Vector2D = Vector2D(x + other.x, z + other.z)
    operator fun minus(other: Vector2D): Vector2D = Vector2D(x - other.x, z - other.z)
    operator fun times(scalar: Float): Vector2D = Vector2D(x * scalar, z * scalar)
    operator fun div(scalar: Float): Vector2D = Vector2D(x / scalar, z / scalar)

    companion object {
        val ZERO = Vector2D(0f, 0f)
        val FORWARD = Vector2D(0f, 1f)
    }
}
