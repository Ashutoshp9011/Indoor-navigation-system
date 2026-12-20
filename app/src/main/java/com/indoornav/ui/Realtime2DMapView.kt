package com.indoornav.ui

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.indoornav.data.BuildingNode
import com.indoornav.data.CorridorSide
import com.indoornav.data.IndoorMap
import com.indoornav.data.MapNode
import com.indoornav.data.NavigationEdge
import com.indoornav.data.NodeType
import com.indoornav.data.PathSegment
import com.indoornav.data.RoomGeometry
import com.indoornav.data.RoomSize
import com.indoornav.data.SemanticNodeType
import com.indoornav.data.Vector2D
import com.indoornav.data.analyzeMapTopology
import com.indoornav.data.computeRoomGeometry
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// OpenIndoorMaps-inspired clean 2D architectural floor-plan palette
private val FloorBgColor = Color(0xFFEEF2F6)
private val GridLineColor = Color(0xFFDDE3EC)
private val CorridorWallColor = Color(0xFF8FA0B5)
private val CorridorFillColor = Color(0xFFFFFFFF)
private val CorridorCenterLineColor = Color(0xFF64748B)
private val ActiveCorridorWallColor = Color(0xFFD97706)
private val ActiveCorridorFillColor = Color(0xFFFEF3C7)
private val RoomBorderColor = Color(0xFF526479)
private val DoorColor = Color(0xFF0284C7)
private val JunctionFillColor = Color(0xFFFEF3C7)
private val JunctionBorderColor = Color(0xFFD97706)
private val DeadEndColor = Color(0xFFDC2626)
private val StairsFillColor = Color(0xFFE0E7FF)
private val StairsStrokeColor = Color(0xFF4338CA)
private val ElevatorFillColor = Color(0xFFCCFBF1)
private val ElevatorStrokeColor = Color(0xFF0F766E)
private val PoiColor = Color(0xFFF59E0B)
private val EntranceColor = Color(0xFF16A34A)
private val ExitColor = Color(0xFFDC2626)
private val UserBlueColor = Color(0xFF0284C7)

private val RoomFillPalette = listOf(
    Color(0xFFDCEEFB), // soft sky
    Color(0xFFE6F4EA), // soft sage
    Color(0xFFFEF3C7), // soft warm sand
    Color(0xFFEDE9FE), // soft lavender
    Color(0xFFFCE7F3), // soft blush
    Color(0xFFE0F2FE)  // pale cyan
)

/**
 * Clean 2D Architectural Top-Down Indoor Floor Plan Renderer (OpenIndoorMaps style).
 *
 * Renders:
 * - Seamless corridors with crisp walls, inner walkway fills, centerlines, and distance pills.
 * - Oriented rooms attached to LEFT or RIGHT of corridors with clear boundaries and labels.
 * - Doors connecting rooms to their corridor walls (plus standalone door points).
 * - Junctions (3+ corridor branches meeting or explicit JUNCTION nodes).
 * - Dead ends (degree-1 terminal corridor endpoints).
 * - Stairs and elevators with clear architectural symbols and linked floor badges.
 * - Smooth pinch-to-zoom and panning when [enableGestures] is true.
 */
@Composable
fun Realtime2DMapView(
    nodes: List<MapNode>,
    segments: List<PathSegment>,
    currentPosition: Vector2D,
    currentHeading: Vector2D = Vector2D.FORWARD,
    isMapping: Boolean = false,
    buildingNodes: List<BuildingNode> = emptyList(),
    navigationEdges: List<NavigationEdge> = emptyList(),
    corridorWidthMeters: Float = IndoorMap.DEFAULT_CORRIDOR_WIDTH_METERS,
    enableGestures: Boolean = false,
    floorLabel: String? = null,
    activeAnchorNodeId: Int? = null,
    floorLabelsById: Map<String, String> = emptyMap(),
    selectedNodeId: String? = null,
    onBuildingNodeClick: ((BuildingNode?) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var showLegend by remember { mutableStateOf(false) }

    val roomGeometries = remember(buildingNodes, corridorWidthMeters) {
        buildingNodes
            .filter { it.type == SemanticNodeType.ROOM }
            .map { computeRoomGeometry(it, corridorWidthMeters) }
    }

    val topology = remember(nodes, segments) {
        analyzeMapTopology(nodes, segments)
    }

    val currentNodes by rememberUpdatedState(nodes)
    val currentBuildingNodes by rememberUpdatedState(buildingNodes)
    val currentRoomGeometries by rememberUpdatedState(roomGeometries)
    val currentPos by rememberUpdatedState(currentPosition)
    val currentOnNodeClick by rememberUpdatedState(onBuildingNodeClick)

    fun buildViewport(width: Float, height: Float, currentZoom: Float, currentPan: Offset): MapViewport {
        val allPoints = mutableListOf<Vector2D>()
        currentNodes.forEach { allPoints.add(Vector2D(it.x, it.z)) }
        currentRoomGeometries.forEach { allPoints.addAll(it.corners) }
        currentBuildingNodes.forEach {
            if (it.type != SemanticNodeType.ROOM) {
                allPoints.add(Vector2D(it.x, it.z))
            }
        }
        if (isMapping) {
            allPoints.add(currentPos)
        }
        if (allPoints.isEmpty()) {
            allPoints.add(Vector2D.ZERO)
        }

        val halfCorridor = corridorWidthMeters / 2f
        val minX = allPoints.minOf { it.x } - halfCorridor
        val maxX = allPoints.maxOf { it.x } + halfCorridor
        val minZ = allPoints.minOf { it.z } - halfCorridor
        val maxZ = allPoints.maxOf { it.z } + halfCorridor

        val padding = if (minOf(width, height) < 300f) 28f else 56f
        val spanX = (maxX - minX).coerceAtLeast(8f)
        val spanZ = (maxZ - minZ).coerceAtLeast(8f)
        val availWidth = (width - 2f * padding).coerceAtLeast(10f)
        val availHeight = (height - 2f * padding).coerceAtLeast(10f)

        val baseScale = minOf(availWidth / spanX, availHeight / spanZ)
        val scale = baseScale * currentZoom
        val centerX = (minX + maxX) / 2f
        val centerZ = (minZ + maxZ) / 2f

        return MapViewport(
            width = width,
            height = height,
            halfCorridor = halfCorridor,
            spanX = spanX,
            spanZ = spanZ,
            centerX = centerX,
            centerZ = centerZ,
            baseScale = baseScale,
            scale = scale,
            viewCenterX = width / 2f + currentPan.x,
            viewCenterZ = height / 2f + currentPan.y
        )
    }

    fun clampPan(rawPan: Offset, width: Float, height: Float, targetZoom: Float): Offset {
        if (width <= 0f || height <= 0f) return rawPan
        val vp = buildViewport(width, height, targetZoom, Offset.Zero)
        val maxPanX = (vp.spanX * vp.scale * 0.5f) + (width * 0.35f)
        val maxPanY = (vp.spanZ * vp.scale * 0.5f) + (height * 0.35f)
        return Offset(
            x = rawPan.x.coerceIn(-maxPanX, maxPanX),
            y = rawPan.y.coerceIn(-maxPanY, maxPanY)
        )
    }

    // Track whether a zoom/pan transform has been applied so the Fit button appears
    val isTransformed = zoom != 1f || panOffset != Offset.Zero

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(FloorBgColor)
            .clipToBounds()
            .onSizeChanged { canvasSize = it }
            .then(
                if (enableGestures) {
                    Modifier
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                val newZoom = (zoom * gestureZoom).coerceIn(0.5f, 6f)
                                val rawPan = Offset(panOffset.x + pan.x, panOffset.y + pan.y)
                                zoom = newZoom
                                panOffset = clampPan(
                                    rawPan,
                                    canvasSize.width.toFloat(),
                                    canvasSize.height.toFloat(),
                                    newZoom
                                )
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { tap ->
                                    if (zoom > 1.15f || panOffset != Offset.Zero) {
                                        zoom = 1f
                                        panOffset = Offset.Zero
                                    } else {
                                        val w = canvasSize.width.toFloat()
                                        val h = canvasSize.height.toFloat()
                                        val targetZoom = 2.2f
                                        val shift = Offset(
                                            x = (w / 2f - tap.x) * (targetZoom - 1f),
                                            y = (h / 2f - tap.y) * (targetZoom - 1f)
                                        )
                                        zoom = targetZoom
                                        panOffset = clampPan(shift, w, h, targetZoom)
                                    }
                                },
                                onTap = { tap ->
                                    val callback = currentOnNodeClick ?: return@detectTapGestures
                                    val w = canvasSize.width.toFloat()
                                    val h = canvasSize.height.toFloat()
                                    if (w <= 0f || h <= 0f) return@detectTapGestures
                                    val vp = buildViewport(w, h, zoom, panOffset)
                                    val worldTap = vp.toWorld(tap)
                                    val hit = findTappedBuildingNode(
                                        worldTap = worldTap,
                                        scale = vp.scale,
                                        halfCorridor = vp.halfCorridor,
                                        buildingNodes = currentBuildingNodes,
                                        roomGeometries = currentRoomGeometries
                                    )
                                    callback(hit)
                                }
                            )
                        }
                } else {
                    Modifier
                }
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (nodes.isEmpty() && buildingNodes.isEmpty() && currentPosition == Vector2D.ZERO && !isMapping) {
                val textPaint = Paint().apply {
                    color = android.graphics.Color.parseColor("#64748B")
                    textSize = 32f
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

            val vp = buildViewport(size.width, size.height, zoom, panOffset)
            val halfCorridor = vp.halfCorridor
            val scale = vp.scale
            val centerX = vp.centerX
            val centerZ = vp.centerZ
            val viewCenterX = vp.viewCenterX
            val viewCenterZ = vp.viewCenterZ

            fun toScreen(v: Vector2D): Offset = vp.toScreen(v)

            val corridorWidthPx = (corridorWidthMeters * scale).coerceAtLeast(10f)
            val wallThicknessPx = (scale * 0.14f).coerceIn(2f, 5f)
            val isCompact = size.minDimension < 260f

            // 1. Subtle architectural grid (adapts to zoom)
            val gridStepMeters = when {
                scale > 45f -> 1f
                scale > 20f -> 2f
                else -> 5f
            }
            val visibleMinX = centerX - (viewCenterX / scale) - gridStepMeters
            val visibleMaxX = centerX + ((size.width - viewCenterX) / scale) + gridStepMeters
            val visibleMinZ = centerZ - ((size.height - viewCenterZ) / scale) - gridStepMeters
            val visibleMaxZ = centerZ + (viewCenterZ / scale) + gridStepMeters

            var gx = (kotlin.math.floor(visibleMinX / gridStepMeters) * gridStepMeters)
            while (gx <= visibleMaxX) {
                val p1 = toScreen(Vector2D(gx, visibleMinZ))
                val p2 = toScreen(Vector2D(gx, visibleMaxZ))
                drawLine(GridLineColor, p1, p2, strokeWidth = 1f)
                gx += gridStepMeters
            }
            var gz = (kotlin.math.floor(visibleMinZ / gridStepMeters) * gridStepMeters)
            while (gz <= visibleMaxZ) {
                val p1 = toScreen(Vector2D(visibleMinX, gz))
                val p2 = toScreen(Vector2D(visibleMaxX, gz))
                drawLine(GridLineColor, p1, p2, strokeWidth = 1f)
                gz += gridStepMeters
            }

            val nodeMap = nodes.associateBy { it.id }

            // 2. Room Blocks (drawn behind corridor wall edges for clean crisp junctions)
            val roomLabelPaint = Paint().apply {
                color = android.graphics.Color.parseColor("#1E293B")
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
            }
            val subLabelPaint = Paint().apply {
                color = android.graphics.Color.parseColor("#475569")
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
            }

            for ((index, roomGeom) in roomGeometries.withIndex()) {
                val screenCorners = roomGeom.corners.map { toScreen(it) }
                val roomPath = Path().apply {
                    moveTo(screenCorners[0].x, screenCorners[0].y)
                    for (i in 1 until screenCorners.size) {
                        lineTo(screenCorners[i].x, screenCorners[i].y)
                    }
                    close()
                }

                val fillColor = RoomFillPalette[
                    (roomGeom.node.name.hashCode().let { if (it < 0) -it else it } + index) % RoomFillPalette.size
                ]
                val isSelected = roomGeom.node.id == selectedNodeId
                drawPath(path = roomPath, color = fillColor)
                drawPath(
                    path = roomPath,
                    color = if (isSelected) DoorColor else RoomBorderColor,
                    style = Stroke(
                        width = if (isSelected) (wallThicknessPx * 1.6f).coerceAtLeast(3.5f) else (wallThicknessPx * 0.9f).coerceAtLeast(1.8f),
                        join = StrokeJoin.Miter
                    )
                )

                // Room label centered in room footprint
                val roomCenter = toScreen(roomGeom.center)
                val edgeW = hypot(
                    screenCorners[1].x - screenCorners[0].x,
                    screenCorners[1].y - screenCorners[0].y
                )
                val edgeD = hypot(
                    screenCorners[3].x - screenCorners[0].x,
                    screenCorners[3].y - screenCorners[0].y
                )
                val minEdge = minOf(edgeW, edgeD)
                if (!isCompact && minEdge > 26f) {
                    val fontSize = (minEdge * 0.24f).coerceIn(14f, 28f)
                    roomLabelPaint.textSize = fontSize
                    val label = if (roomGeom.node.name.length > 14 && minEdge < 85f) {
                        roomGeom.node.name.take(12) + "…"
                    } else {
                        roomGeom.node.name
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        roomCenter.x,
                        roomCenter.y + fontSize * 0.35f,
                        roomLabelPaint
                    )
                }
            }

            // 3. Corridors — Pass A: Outer walls (merged seamlessly with round caps)
            for (segment in segments) {
                val startNode = nodeMap[segment.startNodeId] ?: continue
                val endNode = nodeMap[segment.endNodeId] ?: continue
                val p1 = toScreen(Vector2D(startNode.x, startNode.z))
                val p2 = toScreen(Vector2D(endNode.x, endNode.z))
                drawLine(
                    color = CorridorWallColor,
                    start = p1,
                    end = p2,
                    strokeWidth = corridorWidthPx + wallThicknessPx * 2f,
                    cap = StrokeCap.Round
                )
            }

            // Active walking corridor wall pass
            val activeStart = if (isMapping && nodes.isNotEmpty()) {
                val anchor = activeAnchorNodeId?.let { nodeMap[it] }
                    ?: nodes.lastOrNull { it.type != NodeType.END }
                    ?: nodes.last()
                Vector2D(anchor.x, anchor.z)
            } else null

            if (activeStart != null) {
                val p1 = toScreen(activeStart)
                val p2 = toScreen(currentPosition)
                drawLine(
                    color = ActiveCorridorWallColor,
                    start = p1,
                    end = p2,
                    strokeWidth = corridorWidthPx + wallThicknessPx * 2f,
                    cap = StrokeCap.Round
                )
            }

            // 4. Corridors — Pass B: Seamless inner white walkway floor
            for (segment in segments) {
                val startNode = nodeMap[segment.startNodeId] ?: continue
                val endNode = nodeMap[segment.endNodeId] ?: continue
                val p1 = toScreen(Vector2D(startNode.x, startNode.z))
                val p2 = toScreen(Vector2D(endNode.x, endNode.z))
                drawLine(
                    color = CorridorFillColor,
                    start = p1,
                    end = p2,
                    strokeWidth = corridorWidthPx,
                    cap = StrokeCap.Round
                )
            }

            if (activeStart != null) {
                val p1 = toScreen(activeStart)
                val p2 = toScreen(currentPosition)
                drawLine(
                    color = ActiveCorridorFillColor,
                    start = p1,
                    end = p2,
                    strokeWidth = corridorWidthPx,
                    cap = StrokeCap.Round
                )
            }

            // 5. Corridor centerline dashed path + distance pill labels
            val centerDash = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
            val distPaint = Paint().apply {
                color = android.graphics.Color.parseColor("#0F172A")
                textSize = if (isCompact) 18f else 22f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
            }
            val pillBgPaint = Paint().apply {
                color = android.graphics.Color.argb(235, 255, 255, 255)
                isAntiAlias = true
            }
            val pillBorderPaint = Paint().apply {
                color = android.graphics.Color.parseColor("#CBD5E1")
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                isAntiAlias = true
            }

            for (segment in segments) {
                val startNode = nodeMap[segment.startNodeId] ?: continue
                val endNode = nodeMap[segment.endNodeId] ?: continue
                val p1 = toScreen(Vector2D(startNode.x, startNode.z))
                val p2 = toScreen(Vector2D(endNode.x, endNode.z))

                drawLine(
                    color = CorridorCenterLineColor.copy(alpha = 0.5f),
                    start = p1,
                    end = p2,
                    strokeWidth = if (isCompact) 2f else 3f,
                    cap = StrokeCap.Round,
                    pathEffect = centerDash
                )

                val screenLen = hypot(p2.x - p1.x, p2.y - p1.y)
                if (!isCompact && screenLen > 56f && segment.distanceMeters >= 0.1f) {
                    val midX = (p1.x + p2.x) / 2f
                    val midY = (p1.y + p2.y) / 2f
                    drawPillLabel(
                        text = String.format("%.1f m", segment.distanceMeters),
                        cx = midX,
                        cy = midY,
                        textPaint = distPaint,
                        bgPaint = pillBgPaint,
                        borderPaint = pillBorderPaint
                    )
                }
            }

            if (activeStart != null) {
                val p1 = toScreen(activeStart)
                val p2 = toScreen(currentPosition)
                drawLine(
                    color = ActiveCorridorWallColor,
                    start = p1,
                    end = p2,
                    strokeWidth = if (isCompact) 2.5f else 3.5f,
                    cap = StrokeCap.Round,
                    pathEffect = centerDash
                )
                val segDist = (currentPosition - activeStart).length
                val screenLen = hypot(p2.x - p1.x, p2.y - p1.y)
                if (!isCompact && screenLen > 56f && segDist > 0.2f) {
                    drawPillLabel(
                        text = String.format("%.1f m", segDist),
                        cx = (p1.x + p2.x) / 2f,
                        cy = (p1.y + p2.y) / 2f,
                        textPaint = distPaint,
                        bgPaint = pillBgPaint,
                        borderPaint = pillBorderPaint
                    )
                }
            }

            // 6. Room Doors & Connector Lines (connecting every room to its corridor)
            val doorWidthPx = (scale * 0.85f).coerceIn(6f, 22f)
            for (roomGeom in roomGeometries) {
                val doorScreen = toScreen(roomGeom.doorPoint)
                val corridorAnchor = toScreen(Vector2D(roomGeom.node.x, roomGeom.node.z))

                // Subtle dashed navigation link from corridor center to door
                if (navigationEdges.isNotEmpty() || !isCompact) {
                    drawLine(
                        color = DoorColor.copy(alpha = 0.35f),
                        start = corridorAnchor,
                        end = doorScreen,
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                    )
                }

                // Door threshold opening along corridor-room wall
                val forwardScreen = Offset(roomGeom.forward.x, -roomGeom.forward.z)
                val normalScreen = Offset(roomGeom.sideNormal.x, -roomGeom.sideNormal.z)

                val dStart = Offset(
                    doorScreen.x - forwardScreen.x * (doorWidthPx / 2f),
                    doorScreen.y - forwardScreen.y * (doorWidthPx / 2f)
                )
                val dEnd = Offset(
                    doorScreen.x + forwardScreen.x * (doorWidthPx / 2f),
                    doorScreen.y + forwardScreen.y * (doorWidthPx / 2f)
                )
                // White cutout opening the wall
                drawLine(Color.White, dStart, dEnd, strokeWidth = wallThicknessPx * 2.1f)
                // Crisp door leaf tick swinging slightly into room
                val leafTip = Offset(
                    dStart.x + (forwardScreen.x * 0.35f + normalScreen.x * 0.85f) * doorWidthPx * 0.72f,
                    dStart.y + (forwardScreen.y * 0.35f + normalScreen.y * 0.85f) * doorWidthPx * 0.72f
                )
                drawLine(DoorColor, dStart, leafTip, strokeWidth = 2.6f, cap = StrokeCap.Round)
                drawCircle(DoorColor, radius = (if (isCompact) 2.5f else 4f), center = doorScreen)
            }

            // Standalone explicit DOOR nodes (not auto-generated room doors)
            val autoDoorIds = buildingNodes
                .filter { it.type == SemanticNodeType.ROOM }
                .map { it.id }
                .toSet()

            val badgeLabelPaint = Paint().apply {
                color = android.graphics.Color.parseColor("#0F172A")
                textSize = if (isCompact) 14f else 19f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
                setShadowLayer(4f, 0f, 0f, android.graphics.Color.WHITE)
            }

            // 7. Semantic Building Nodes (Doors, Junctions, Stairs, Elevators, POIs, Entrances, Exits)
            for (bNode in buildingNodes) {
                if (bNode.type == SemanticNodeType.ROOM) continue
                // Skip auto-generated room door nodes that are already drawn on the room wall
                if (bNode.type == SemanticNodeType.DOOR && bNode.connectedNodeId in autoDoorIds) continue

                val pos = if (bNode.side != null) {
                    val forward = Vector2D(sin(bNode.rotationRadians), cos(bNode.rotationRadians)).normalized()
                    val sideNorm = if (bNode.side == CorridorSide.RIGHT) {
                        Vector2D(forward.z, -forward.x)
                    } else {
                        Vector2D(-forward.z, forward.x)
                    }
                    toScreen(Vector2D(bNode.x, bNode.z) + sideNorm * (halfCorridor * 0.65f))
                } else {
                    toScreen(Vector2D(bNode.x, bNode.z))
                }

                if (bNode.id == selectedNodeId) {
                    drawCircle(
                        color = DoorColor.copy(alpha = 0.25f),
                        radius = if (isCompact) 14f else 24f,
                        center = pos
                    )
                    drawCircle(
                        color = DoorColor,
                        radius = if (isCompact) 14f else 24f,
                        center = pos,
                        style = Stroke(width = 2.5f)
                    )
                }

                when (bNode.type) {
                    SemanticNodeType.DOOR -> {
                        val r = if (isCompact) 5f else 9f
                        drawCircle(Color.White, radius = r + 2f, center = pos)
                        drawCircle(DoorColor, radius = r, center = pos, style = Stroke(width = 2.5f))
                        if (!isCompact) {
                            drawContext.canvas.nativeCanvas.drawText(bNode.name, pos.x, pos.y - r - 8f, badgeLabelPaint)
                        }
                    }

                    SemanticNodeType.JUNCTION -> {
                        val r = if (isCompact) 8f else 14f
                        drawCircle(JunctionFillColor, radius = r, center = pos)
                        drawCircle(JunctionBorderColor, radius = r, center = pos, style = Stroke(width = 2.5f))
                        if (!isCompact) {
                            drawContext.canvas.nativeCanvas.drawText(
                                bNode.name.ifBlank { "Junction" },
                                pos.x,
                                pos.y - r - 8f,
                                badgeLabelPaint
                            )
                        }
                    }

                    SemanticNodeType.STAIRS -> {
                        drawStairsSymbol(pos, sizePx = if (isCompact) 16f else 28f)
                        if (!isCompact) {
                            val label = buildConnectionLabel(
                                bNode.name.ifBlank { "Stairs" },
                                bNode.connectedFloorId,
                                floorLabelsById
                            )
                            drawContext.canvas.nativeCanvas.drawText(label, pos.x, pos.y + 34f, badgeLabelPaint)
                        }
                    }

                    SemanticNodeType.ELEVATOR -> {
                        drawElevatorSymbol(pos, sizePx = if (isCompact) 16f else 28f)
                        if (!isCompact) {
                            val label = buildConnectionLabel(
                                bNode.name.ifBlank { "Elevator" },
                                bNode.connectedFloorId,
                                floorLabelsById
                            )
                            drawContext.canvas.nativeCanvas.drawText(label, pos.x, pos.y + 34f, badgeLabelPaint)
                        }
                    }

                    SemanticNodeType.ENTRANCE -> {
                        val r = if (isCompact) 7f else 12f
                        drawCircle(Color.White, radius = r + 2.5f, center = pos)
                        drawCircle(EntranceColor, radius = r, center = pos)
                        if (!isCompact) {
                            drawContext.canvas.nativeCanvas.drawText(bNode.name, pos.x, pos.y + r + 20f, badgeLabelPaint)
                        }
                    }

                    SemanticNodeType.EXIT -> {
                        val r = if (isCompact) 7f else 12f
                        drawCircle(Color.White, radius = r + 2.5f, center = pos)
                        drawCircle(ExitColor, radius = r, center = pos)
                        if (!isCompact) {
                            drawContext.canvas.nativeCanvas.drawText(bNode.name, pos.x, pos.y + r + 20f, badgeLabelPaint)
                        }
                    }

                    SemanticNodeType.POI -> {
                        val r = if (isCompact) 6f else 10f
                        drawCircle(Color.White, radius = r + 2f, center = pos)
                        drawCircle(PoiColor, radius = r, center = pos)
                        if (!isCompact) {
                            drawContext.canvas.nativeCanvas.drawText(bNode.name, pos.x, pos.y - r - 8f, badgeLabelPaint)
                        }
                    }

                    else -> Unit
                }
            }

            // 8. Corridor Nodes (Entrance, Exit, Turns, auto-detected 3+ branch Junctions, Dead Ends)
            val nodeTextPaint = Paint().apply {
                color = android.graphics.Color.parseColor("#334155")
                textSize = if (isCompact) 14f else 19f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
                setShadowLayer(4f, 0f, 0f, android.graphics.Color.WHITE)
            }

            for (node in nodes) {
                val offset = toScreen(Vector2D(node.x, node.z))
                val isJunction = node.id in topology.junctionNodeIds
                val isDeadEnd = node.id in topology.deadEndNodeIds

                when {
                    isJunction -> {
                        val r = if (isCompact) 9f else 16f
                        drawCircle(JunctionFillColor, radius = r, center = offset)
                        drawCircle(JunctionBorderColor, radius = r, center = offset, style = Stroke(width = 3f))
                        if (!isCompact) {
                            val label = node.label.ifBlank { "Junction" }
                            drawContext.canvas.nativeCanvas.drawText(label, offset.x, offset.y - r - 8f, nodeTextPaint)
                        }
                    }

                    node.type == NodeType.START -> {
                        val r = if (isCompact) 8f else 13f
                        drawCircle(Color.White, radius = r + 3f, center = offset)
                        drawCircle(EntranceColor, radius = r, center = offset)
                        if (!isCompact) {
                            drawContext.canvas.nativeCanvas.drawText(
                                node.label.ifBlank { "ENTRANCE" }.uppercase(),
                                offset.x,
                                offset.y + r + 22f,
                                nodeTextPaint
                            )
                        }
                    }

                    node.type == NodeType.END -> {
                        val isLabeledDeadEnd = node.label.equals("Dead End", ignoreCase = true)
                        val r = if (isCompact) 8f else 13f
                        drawCircle(Color.White, radius = r + 3f, center = offset)
                        drawCircle(if (isLabeledDeadEnd) DeadEndColor else ExitColor, radius = r, center = offset)
                        if (isLabeledDeadEnd) {
                            // Subtle crossbar inside circle indicating closed end
                            drawLine(
                                color = Color.White,
                                start = Offset(offset.x - r * 0.45f, offset.y),
                                end = Offset(offset.x + r * 0.45f, offset.y),
                                strokeWidth = 3f,
                                cap = StrokeCap.Round
                            )
                        }
                        if (!isCompact) {
                            val label = if (isLabeledDeadEnd) "DEAD END" else node.label.ifBlank { "EXIT" }.uppercase()
                            drawContext.canvas.nativeCanvas.drawText(
                                label,
                                offset.x,
                                offset.y + r + 22f,
                                nodeTextPaint
                            )
                        }
                    }

                    else -> {
                        val r = if (isCompact) 5f else 8f
                        drawCircle(Color.White, radius = r + 2f, center = offset)
                        drawCircle(
                            color = if (isDeadEnd) DeadEndColor else Color(0xFFF59E0B),
                            radius = r,
                            center = offset
                        )
                        if (!isCompact && isDeadEnd) {
                            drawContext.canvas.nativeCanvas.drawText(
                                "DEAD END",
                                offset.x,
                                offset.y - r - 8f,
                                nodeTextPaint
                            )
                        } else if (!isCompact && node.label.isNotBlank()) {
                            drawContext.canvas.nativeCanvas.drawText(
                                node.label,
                                offset.x,
                                offset.y - r - 8f,
                                nodeTextPaint
                            )
                        }
                    }
                }
            }

            // 9. Live User Position & Direction Arrow during AR Mapping
            if (isMapping) {
                val userOffset = toScreen(currentPosition)
                val outerR = if (isCompact) 14f else 22f
                val innerR = if (isCompact) 6f else 10f

                drawCircle(UserBlueColor.copy(alpha = 0.22f), radius = outerR, center = userOffset)
                drawCircle(Color.White, radius = innerR + 3f, center = userOffset)
                drawCircle(UserBlueColor, radius = innerR, center = userOffset)

                val arrowLen = if (isCompact) 18f else 30f
                val wingBack = if (isCompact) 5f else 8f
                val wingSpread = if (isCompact) 6f else 10f
                val headingNorm = currentHeading.normalized()

                val tip = Offset(
                    userOffset.x + headingNorm.x * arrowLen,
                    userOffset.y - headingNorm.z * arrowLen
                )
                val leftWing = Offset(
                    userOffset.x + (-headingNorm.z * wingSpread - headingNorm.x * wingBack),
                    userOffset.y - (headingNorm.x * wingSpread - headingNorm.z * wingBack)
                )
                val rightWing = Offset(
                    userOffset.x + (headingNorm.z * wingSpread - headingNorm.x * wingBack),
                    userOffset.y - (-headingNorm.x * wingSpread - headingNorm.z * wingBack)
                )
                val arrowPath = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(leftWing.x, leftWing.y)
                    lineTo(userOffset.x, userOffset.y)
                    lineTo(rightWing.x, rightWing.y)
                    close()
                }
                drawPath(arrowPath, UserBlueColor)
            }

            // 10. Clean metric scale bar (bottom-left)
            if (!isCompact) {
                val targetBarPx = 90f
                val rawMeters = targetBarPx / scale
                val niceMeters = when {
                    rawMeters < 1.5f -> 1f
                    rawMeters < 3.5f -> 2f
                    rawMeters < 7.5f -> 5f
                    rawMeters < 15f -> 10f
                    else -> 20f
                }
                val barPx = niceMeters * scale
                val bx = 24f
                val by = size.height - 24f

                drawLine(Color(0xFF334155), Offset(bx, by), Offset(bx + barPx, by), strokeWidth = 3f)
                drawLine(Color(0xFF334155), Offset(bx, by - 6f), Offset(bx, by + 6f), strokeWidth = 3f)
                drawLine(Color(0xFF334155), Offset(bx + barPx, by - 6f), Offset(bx + barPx, by + 6f), strokeWidth = 3f)

                subLabelPaint.textSize = 18f
                subLabelPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                drawContext.canvas.nativeCanvas.drawText(
                    "${niceMeters.toInt()} m",
                    bx + barPx / 2f,
                    by - 10f,
                    subLabelPaint
                )
            }
        }

        // Optional floor badge in top-left corner
        if (!floorLabel.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = floorLabel,
                    color = Color(0xFF0F172A),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Reset zoom/pan chip when gestures are enabled and view was moved
        if (enableGestures && isTransformed) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .background(Color.White.copy(alpha = 0.95f), RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(8.dp))
                    .clickable {
                        zoom = 1f
                        panOffset = Offset.Zero
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "FIT",
                    color = Color(0xFF0284C7),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Compact collapsible Legend toggle chip (OpenIndoorMaps-style map key)
        if (enableGestures) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.94f), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(8.dp))
                        .clickable { showLegend = !showLegend }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (showLegend) "✕ Key" else "Key",
                        color = Color(0xFF334155),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (showLegend) {
                    MapLegendCard()
                }
            }
        }
    }
}

private data class MapViewport(
    val width: Float,
    val height: Float,
    val halfCorridor: Float,
    val spanX: Float,
    val spanZ: Float,
    val centerX: Float,
    val centerZ: Float,
    val baseScale: Float,
    val scale: Float,
    val viewCenterX: Float,
    val viewCenterZ: Float
) {
    fun toScreen(v: Vector2D): Offset = Offset(
        x = viewCenterX + (v.x - centerX) * scale,
        y = viewCenterZ - (v.z - centerZ) * scale
    )

    fun toWorld(offset: Offset): Vector2D = Vector2D(
        x = centerX + (offset.x - viewCenterX) / scale,
        z = centerZ - (offset.y - viewCenterZ) / scale
    )
}

private fun findTappedBuildingNode(
    worldTap: Vector2D,
    scale: Float,
    halfCorridor: Float,
    buildingNodes: List<BuildingNode>,
    roomGeometries: List<RoomGeometry>
): BuildingNode? {
    val autoDoorOwnerIds = buildingNodes
        .filter { it.type == SemanticNodeType.ROOM }
        .map { it.id }
        .toSet()

    // 1. Check small point features first (stairs, elevators, junctions, standalone doors, POIs, entrance, exit)
    val pointHitRadiusMeters = (26f / scale).coerceAtLeast(0.7f)
    var bestNode: BuildingNode? = null
    var bestDist = pointHitRadiusMeters
    for (bNode in buildingNodes) {
        if (bNode.type == SemanticNodeType.ROOM) continue
        if (bNode.type == SemanticNodeType.DOOR && bNode.connectedNodeId in autoDoorOwnerIds) continue

        val worldPos = if (bNode.side != null) {
            val forward = Vector2D(sin(bNode.rotationRadians), cos(bNode.rotationRadians)).normalized()
            val sideNorm = if (bNode.side == CorridorSide.RIGHT) {
                Vector2D(forward.z, -forward.x)
            } else {
                Vector2D(-forward.z, forward.x)
            }
            Vector2D(bNode.x, bNode.z) + sideNorm * (halfCorridor * 0.65f)
        } else {
            Vector2D(bNode.x, bNode.z)
        }
        val d = (worldTap - worldPos).length
        if (d < bestDist) {
            bestDist = d
            bestNode = bNode
        }
    }
    if (bestNode != null) return bestNode

    // 2. Check oriented ROOM rectangles
    for (geom in roomGeometries) {
        val size = geom.node.roomSize ?: RoomSize.MEDIUM
        val rel = worldTap - geom.center
        val localAlong = abs(rel.dot(geom.forward))
        val localAcross = abs(rel.dot(geom.sideNormal))
        if (localAlong <= size.widthMeters / 2f && localAcross <= size.depthMeters / 2f) {
            return geom.node
        }
    }
    return null
}

@Composable
private fun MapLegendCard() {
    Column(
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.96f), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        LegendRow(CorridorWallColor, "Corridor")
        LegendRow(RoomFillPalette[0], "Room", borderColor = RoomBorderColor)
        LegendRow(DoorColor, "Door")
        LegendRow(JunctionBorderColor, "Junction")
        LegendRow(DeadEndColor, "Dead End / Exit")
        LegendRow(StairsStrokeColor, "Stairs")
        LegendRow(ElevatorStrokeColor, "Elevator")
        LegendRow(EntranceColor, "Entrance")
    }
}

@Composable
private fun LegendRow(
    color: Color,
    label: String,
    borderColor: Color? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(color, CircleShape)
                .then(
                    if (borderColor != null) {
                        Modifier.border(1.dp, borderColor, CircleShape)
                    } else Modifier
                )
        )
        Text(
            text = label,
            color = Color(0xFF1E293B),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun DrawScope.drawPillLabel(
    text: String,
    cx: Float,
    cy: Float,
    textPaint: Paint,
    bgPaint: Paint,
    borderPaint: Paint
) {
    val textWidth = textPaint.measureText(text)
    val metrics = textPaint.fontMetrics
    val padH = 10f
    val padV = 5f
    val halfW = textWidth / 2f + padH
    val halfH = (metrics.descent - metrics.ascent) / 2f + padV
    val rect = RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
    val radius = halfH

    drawContext.canvas.nativeCanvas.drawRoundRect(rect, radius, radius, bgPaint)
    drawContext.canvas.nativeCanvas.drawRoundRect(rect, radius, radius, borderPaint)
    val textY = cy - (metrics.ascent + metrics.descent) / 2f
    drawContext.canvas.nativeCanvas.drawText(text, cx, textY, textPaint)
}

private fun DrawScope.drawStairsSymbol(center: Offset, sizePx: Float) {
    val half = sizePx / 2f
    val topLeft = Offset(center.x - half, center.y - half)
    val rectSize = androidx.compose.ui.geometry.Size(sizePx, sizePx)

    drawRoundRect(
        color = StairsFillColor,
        topLeft = topLeft,
        size = rectSize,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f)
    )
    drawRoundRect(
        color = StairsStrokeColor,
        topLeft = topLeft,
        size = rectSize,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f),
        style = Stroke(width = 2.5f)
    )

    // Parallel stair treads
    val steps = 4
    val pad = sizePx * 0.2f
    val innerSpan = sizePx - pad * 2f
    for (i in 0 until steps) {
        val y = topLeft.y + pad + innerSpan * (i.toFloat() / (steps - 1))
        drawLine(
            color = StairsStrokeColor,
            start = Offset(topLeft.x + pad, y),
            end = Offset(topLeft.x + sizePx - pad, y),
            strokeWidth = 2.2f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawElevatorSymbol(center: Offset, sizePx: Float) {
    val half = sizePx / 2f
    val topLeft = Offset(center.x - half, center.y - half)
    val rectSize = androidx.compose.ui.geometry.Size(sizePx, sizePx)

    drawRoundRect(
        color = ElevatorFillColor,
        topLeft = topLeft,
        size = rectSize,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f)
    )
    drawRoundRect(
        color = ElevatorStrokeColor,
        topLeft = topLeft,
        size = rectSize,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f),
        style = Stroke(width = 2.5f)
    )

    // Elevator shaft X diagonals
    val pad = sizePx * 0.2f
    drawLine(
        color = ElevatorStrokeColor,
        start = Offset(topLeft.x + pad, topLeft.y + pad),
        end = Offset(topLeft.x + sizePx - pad, topLeft.y + sizePx - pad),
        strokeWidth = 2.2f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = ElevatorStrokeColor,
        start = Offset(topLeft.x + sizePx - pad, topLeft.y + pad),
        end = Offset(topLeft.x + pad, topLeft.y + sizePx - pad),
        strokeWidth = 2.2f,
        cap = StrokeCap.Round
    )
}

private fun buildConnectionLabel(
    name: String,
    connectedFloorId: String?,
    floorLabelsById: Map<String, String> = emptyMap()
): String {
    if (connectedFloorId.isNullOrBlank()) return name
    val floorTag = floorLabelsById[connectedFloorId]?.takeIf { it.isNotBlank() }
        ?: connectedFloorId.replace("floor-", "F").uppercase()
    return "$name → $floorTag"
}
