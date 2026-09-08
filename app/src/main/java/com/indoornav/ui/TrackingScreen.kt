package com.indoornav.ui

import androidx.compose.runtime.Composable
import com.indoornav.tracking.PoseTracker

/**
 * Backward compatibility wrapper forwarding to MappingScreen.
 */
@Composable
fun TrackingScreen(poseTracker: PoseTracker) {
    MappingScreen(
        poseTracker = poseTracker,
        onBackClick = {},
        onFinishMapping = {}
    )
}
