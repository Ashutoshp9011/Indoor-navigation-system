package com.indoornav.data

/**
 * Configuration parameters for ARCore camera pose tracking and noise reduction.
 * Centralized to avoid hard-coded assumptions across the codebase.
 */
data class TrackingConfig(
    /**
     * Minimum signed movement along the active segment required to register displacement (meters).
     * Filters micro-jitter and standing noise.
     */
    val positionNoiseThresholdMeters: Float = 0.01f,

    /**
     * Minimum physical distance (in meters) for a completed segment to be recorded as a valid segment.
     */
    val minSegmentDistanceMeters: Float = 0.10f,

    /**
     * Sudden displacement jump threshold (in meters).
     * If ARCore relocalizes and jumps more than this threshold between frames,
     * the jump is treated as a relocalization event and rejected from distance accumulation.
     */
    val maxSingleFrameJumpMeters: Float = 1.20f,

    /**
     * Minimum time interval between successive pose updates processed (ms).
     */
    val minTimeBetweenUpdatesMs: Long = 16L
)
