package com.indoornav.mapping

import com.indoornav.data.Pose
import com.indoornav.data.Vector2D

/**
 * A point on the flattened 2D top-down map.
 * mapX = horizontal X (left/right), mapY = horizontal Z (forward/back).
 */
data class MapPoint(
    val mapX: Float,
    val mapY: Float
)

fun Pose.toMapPoint(): MapPoint = MapPoint(mapX = x, mapY = z)
fun Vector2D.toMapPoint(): MapPoint = MapPoint(mapX = x, mapY = z)
