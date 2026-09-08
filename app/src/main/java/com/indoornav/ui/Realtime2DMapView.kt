package com.indoornav.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import com.indoornav.data.MapNode
import com.indoornav.data.NodeType
import com.indoornav.data.PathSegment
import com.indoornav.data.Vector2D
import kotlin.math.cos
import kotlin.math.sin

/**
 * 2D Top-Down Indoor Map Renderer.
 * Renders nodes, segments, segment distance labels, and current user position
 * with heading arrow onto a horizontal floor plan.
 */
@Composable
fun Realtime2DMapView(
    nodes: List<MapNode>,
    segments: List<PathSegment>,
    currentPosition: Vector2D,
    currentHeading: Vector2D = Vector2D.FORWARD,
    isMapping: Boolean = false,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF141820))
    ) {
        if (nodes.isEmpty() && currentPosition == Vector2D.ZERO && !isMapping) {
            // Draw empty placeholder text
            val textPaint = Paint().apply {
                color = android.graphics.Color.GRAY
                textSize = 36f
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
            }
            drawContext.canvas.nativeCanvas.drawText(
                "Map will appear here after START",
                size.width / 2f,
                size.height / 2f,
                textPaint
            )
            return@Canvas
        }

        // Collect all coordinates to compute bounding box
        val allPoints = mutableListOf<Vector2D>()
        nodes.forEach { allPoints.add(Vector2D(it.x, it.z)) }
        if (isMapping) {
            allPoints.add(currentPosition)
        }
        if (allPoints.isEmpty()) {
            allPoints.add(Vector2D.ZERO)
        }

        val padding = 60f
        val minX = allPoints.minOf { it.x }
        val maxX = allPoints.maxOf { it.x }
        val minZ = allPoints.minOf { it.z }
        val maxZ = allPoints.maxOf { it.z }

        // Give at least 6m minimum span so the map isn't infinitely zoomed on a 10cm movement
        val spanX = (maxX - minX).coerceAtLeast(6f)
        val spanZ = (maxZ - minZ).coerceAtLeast(6f)

        val availWidth = (size.width - 2 * padding).coerceAtLeast(10f)
        val availHeight = (size.height - 2 * padding).coerceAtLeast(10f)

        val scale = minOf(availWidth / spanX, availHeight / spanZ)

        // Center the trajectory in the viewport
        val centerX = (minX + maxX) / 2f
        val centerZ = (minZ + maxZ) / 2f
        val viewCenterX = size.width / 2f
        val viewCenterZ = size.height / 2f

        fun toScreen(v: Vector2D): Offset {
            val sx = viewCenterX + (v.x - centerX) * scale
            // Flip Z so that positive Z (forward) points UP on screen
            val sy = viewCenterZ - (v.z - centerZ) * scale
            return Offset(sx, sy)
        }

        // 1. Draw subtle background grid
        val gridSpacingMeters = 2f
        val gridColor = Color(0xFF1E2633)
        val startGridX = ((minX / gridSpacingMeters).toInt() - 2) * gridSpacingMeters
        val endGridX = ((maxX / gridSpacingMeters).toInt() + 2) * gridSpacingMeters
        val startGridZ = ((minZ / gridSpacingMeters).toInt() - 2) * gridSpacingMeters
        val endGridZ = ((maxZ / gridSpacingMeters).toInt() + 2) * gridSpacingMeters

        var gx = startGridX
        while (gx <= endGridX) {
            val p1 = toScreen(Vector2D(gx, startGridZ))
            val p2 = toScreen(Vector2D(gx, endGridZ))
            drawLine(gridColor, p1, p2, strokeWidth = 1.5f)
            gx += gridSpacingMeters
        }

        var gz = startGridZ
        while (gz <= endGridZ) {
            val p1 = toScreen(Vector2D(startGridX, gz))
            val p2 = toScreen(Vector2D(endGridX, gz))
            drawLine(gridColor, p1, p2, strokeWidth = 1.5f)
            gz += gridSpacingMeters
        }

        // Paints for text labels
        val distancePaint = Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }

        val nodeLabelPaint = Paint().apply {
            color = android.graphics.Color.LTGRAY
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
            setShadowLayer(3f, 0f, 0f, android.graphics.Color.BLACK)
        }

        // Map lookup for nodes
        val nodeMap = nodes.associateBy { it.id }

        // 2. Draw completed segments
        for (segment in segments) {
            val start = nodeMap[segment.startNodeId]
            val end = nodeMap[segment.endNodeId]
            if (start != null && end != null) {
                val p1 = toScreen(Vector2D(start.x, start.z))
                val p2 = toScreen(Vector2D(end.x, end.z))

                // Line
                drawLine(
                    color = Color(0xFF4FC3F7),
                    start = p1,
                    end = p2,
                    strokeWidth = 8f,
                    cap = StrokeCap.Round
                )

                // Segment distance label at midpoint
                val midX = (p1.x + p2.x) / 2f
                val midY = (p1.y + p2.y) / 2f - 12f
                val distText = String.format("%.1f m", segment.distanceMeters)
                drawContext.canvas.nativeCanvas.drawText(distText, midX, midY, distancePaint)
            }
        }

        // 3. Draw active segment currently being walked
        if (isMapping && nodes.isNotEmpty()) {
            val lastNode = nodes.last()
            val start = toScreen(Vector2D(lastNode.x, lastNode.z))
            val current = toScreen(currentPosition)

            drawLine(
                color = Color(0xFFFFD54F),
                start = start,
                end = current,
                strokeWidth = 8f,
                cap = StrokeCap.Round
            )

            // Current walking distance text
            val curMidX = (start.x + current.x) / 2f
            val curMidY = (start.y + current.y) / 2f - 12f
            val segmentLength = Vector2D(currentPosition.x - lastNode.x, currentPosition.z - lastNode.z).length
            if (segmentLength > 0.3f) {
                val liveText = String.format("%.1f m", segmentLength)
                drawContext.canvas.nativeCanvas.drawText(liveText, curMidX, curMidY, distancePaint)
            }
        }

        // 4. Draw Nodes
        for (node in nodes) {
            val offset = toScreen(Vector2D(node.x, node.z))
            when (node.type) {
                NodeType.START -> {
                    // Entrance / Start: Green outer ring and solid center
                    drawCircle(Color(0xFF2E7D32), radius = 18f, center = offset)
                    drawCircle(Color(0xFF4CAF50), radius = 12f, center = offset)
                    drawContext.canvas.nativeCanvas.drawText(
                        "ENTRANCE",
                        offset.x,
                        offset.y + 36f,
                        nodeLabelPaint
                    )
                }
                NodeType.TURN_LEFT, NodeType.TURN_RIGHT, NodeType.TURN -> {
                    // Turn node: Amber dot with turn indicator
                    drawCircle(Color(0xFFFFB300), radius = 14f, center = offset)
                    drawCircle(Color(0xFF263238), radius = 8f, center = offset)
                    val label = if (node.type == NodeType.TURN_LEFT) "LEFT" else "RIGHT"
                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        offset.x,
                        offset.y - 20f,
                        nodeLabelPaint
                    )
                }
                NodeType.END -> {
                    // End / Exit: Red node
                    drawCircle(Color(0xFFC62828), radius = 18f, center = offset)
                    drawCircle(Color(0xFFEF5350), radius = 12f, center = offset)
                    drawContext.canvas.nativeCanvas.drawText(
                        "EXIT",
                        offset.x,
                        offset.y + 36f,
                        nodeLabelPaint
                    )
                }
            }
        }

        // 5. Draw Current User Position & Direction Arrow
        if (isMapping) {
            val userOffset = toScreen(currentPosition)

            // Pulsing / glowing outer circle
            drawCircle(Color(0x5500E5FF), radius = 24f, center = userOffset)
            drawCircle(Color(0xFF00E5FF), radius = 12f, center = userOffset)

            // Heading indicator arrow pointing along currentHeading
            val arrowLength = 32f
            val headingNorm = currentHeading.normalized()
            // In screen coordinates: dx = headingNorm.x, dy = -headingNorm.z (flip Z)
            val arrowTip = Offset(
                userOffset.x + headingNorm.x * arrowLength,
                userOffset.y - headingNorm.z * arrowLength
            )

            val arrowPath = Path().apply {
                moveTo(arrowTip.x, arrowTip.y)
                // Left wing
                val leftWing = Offset(
                    userOffset.x + (-headingNorm.z * 10f - headingNorm.x * 6f),
                    userOffset.y - (headingNorm.x * 10f - headingNorm.z * 6f)
                )
                lineTo(leftWing.x, leftWing.y)
                lineTo(userOffset.x, userOffset.y)
                // Right wing
                val rightWing = Offset(
                    userOffset.x + (headingNorm.z * 10f - headingNorm.x * 6f),
                    userOffset.y - (-headingNorm.x * 10f - headingNorm.z * 6f)
                )
                lineTo(rightWing.x, rightWing.y)
                close()
            }
            drawPath(arrowPath, Color(0xFF00E5FF))
        }
    }
}
