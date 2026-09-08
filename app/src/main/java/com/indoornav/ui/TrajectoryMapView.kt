package com.indoornav.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.indoornav.data.Vector2D
import com.indoornav.mapping.MapPoint

/**
 * Backward compatibility wrapper forwarding to Realtime2DMapView.
 */
@Composable
fun TrajectoryMapView(
    trajectory: List<MapPoint>,
    modifier: Modifier = Modifier
) {
    Realtime2DMapView(
        nodes = emptyList(),
        segments = emptyList(),
        currentPosition = trajectory.lastOrNull()?.let { Vector2D(it.mapX, it.mapY) } ?: Vector2D.ZERO,
        isMapping = false,
        modifier = modifier
    )
}
