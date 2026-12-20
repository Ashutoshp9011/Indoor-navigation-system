package com.indoornav.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

import kotlin.math.cos
import kotlin.math.sin

/**
 * Type of node along the indoor navigation path.
 */
enum class NodeType {
    START,
    TURN_LEFT,
    TURN_RIGHT,
    TURN,
    END
}

/**
 * Side of the corridor where a room or POI is located.
 */
enum class CorridorSide {
    LEFT,
    RIGHT
}

/**
 * Semantic types used for building map nodes.
 */
enum class SemanticNodeType {
    ROOM,
    DOOR,
    POI,
    JUNCTION,
    STAIRS,
    ELEVATOR,
    ENTRANCE,
    EXIT
}

/**
 * Approximate room block dimensions in meters.
 *
 * Width: parallel to corridor direction.
 * Depth: perpendicular to corridor direction.
 */
enum class RoomSize(
    val widthMeters: Float,
    val depthMeters: Float
) {
    SMALL(3f, 3f),
    MEDIUM(4f, 4f),
    LARGE(6f, 4f)
}

/**
 * A point in the 2D indoor map coordinate system.
 */
data class MapNode(
    val id: Int,
    val x: Float,
    val z: Float,
    val type: NodeType,
    val label: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("x", x.toDouble())
        put("z", z.toDouble())
        put("type", type.name)
        put("label", label)
    }

    companion object {
        fun fromJson(json: JSONObject): MapNode = MapNode(
            id = json.getInt("id"),
            x = json.getDouble("x").toFloat(),
            z = json.getDouble("z").toFloat(),
            type = NodeType.valueOf(json.getString("type")),
            label = json.optString("label", "")
        )
    }
}

/**
 * A straight path segment connecting two path nodes.
 */
data class PathSegment(
    val id: Int,
    val startNodeId: Int,
    val endNodeId: Int,
    val distanceMeters: Float,
    val directionRadians: Float
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("startNodeId", startNodeId)
        put("endNodeId", endNodeId)
        put("distanceMeters", distanceMeters.toDouble())
        put("directionRadians", directionRadians.toDouble())
    }

    companion object {
        fun fromJson(json: JSONObject): PathSegment = PathSegment(
            id = json.getInt("id"),
            startNodeId = json.getInt("startNodeId"),
            endNodeId = json.getInt("endNodeId"),
            distanceMeters = json.getDouble("distanceMeters").toFloat(),
            directionRadians = json.getDouble("directionRadians").toFloat()
        )
    }
}

/**
 * A semantic building node placed by the admin.
 *
 * For a ROOM, x and z represent its corridor attachment position,
 * side identifies which side of the corridor it belongs to,
 * and rotationRadians stores its alignment with the corridor.
 *
 * For STAIRS and ELEVATOR, connectedFloorId (and optional connectedNodeId)
 * identify the destination floor linked vertically.
 */
data class BuildingNode(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: SemanticNodeType,
    val x: Float,
    val z: Float,
    val side: CorridorSide? = null,
    val roomSize: RoomSize? = null,
    val rotationRadians: Float = 0f,
    val floorId: String = "floor-1",
    val connectedFloorId: String? = null,
    val connectedNodeId: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("type", type.name)
        put("x", x.toDouble())
        put("z", z.toDouble())
        put("rotationRadians", rotationRadians.toDouble())
        put("floorId", floorId)

        side?.let { put("side", it.name) }
        roomSize?.let { put("roomSize", it.name) }
        connectedFloorId?.let { put("connectedFloorId", it) }
        connectedNodeId?.let { put("connectedNodeId", it) }
    }

    companion object {
        fun fromJson(json: JSONObject): BuildingNode {
            val sideValue = json.optString("side", "")
            val sizeValue = json.optString("roomSize", "")
            val connectedFloor = json.optString("connectedFloorId", "")
            val connectedNode = json.optString("connectedNodeId", "")

            return BuildingNode(
                id = json.optString("id", UUID.randomUUID().toString()),
                name = json.optString("name", ""),
                type = SemanticNodeType.valueOf(json.getString("type")),
                x = json.getDouble("x").toFloat(),
                z = json.getDouble("z").toFloat(),
                side = sideValue
                    .takeIf { it.isNotBlank() }
                    ?.let { CorridorSide.valueOf(it) },
                roomSize = sizeValue
                    .takeIf { it.isNotBlank() }
                    ?.let { RoomSize.valueOf(it) },
                rotationRadians = json.optDouble(
                    "rotationRadians", 0.0
                ).toFloat(),
                floorId = json.optString("floorId", "floor-1"),
                connectedFloorId = connectedFloor.takeIf { it.isNotBlank() },
                connectedNodeId = connectedNode.takeIf { it.isNotBlank() }
            )
        }
    }
}

/**
 * A navigable connection between two semantic building nodes.
 */
data class NavigationEdge(
    val id: String = UUID.randomUUID().toString(),
    val fromNodeId: String,
    val toNodeId: String,
    val distanceMeters: Float,
    val bidirectional: Boolean = true,
    val accessible: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("fromNodeId", fromNodeId)
        put("toNodeId", toNodeId)
        put("distanceMeters", distanceMeters.toDouble())
        put("bidirectional", bidirectional)
        put("accessible", accessible)
    }

    companion object {
        fun fromJson(json: JSONObject): NavigationEdge =
            NavigationEdge(
                id = json.optString(
                    "id", UUID.randomUUID().toString()
                ),
                fromNodeId = json.getString("fromNodeId"),
                toNodeId = json.getString("toNodeId"),
                distanceMeters = json.getDouble(
                    "distanceMeters"
                ).toFloat(),
                bidirectional = json.optBoolean(
                    "bidirectional", true
                ),
                accessible = json.optBoolean(
                    "accessible", true
                )
            )
    }
}

/**
 * Derived 2D rectangle geometry for a ROOM node anchored flush against a corridor wall.
 */
data class RoomGeometry(
    val node: BuildingNode,
    val center: Vector2D,
    val doorPoint: Vector2D,
    val corners: List<Vector2D>,
    val forward: Vector2D,
    val sideNormal: Vector2D
)

/**
 * Computed structural topology of a floor map's corridor network.
 */
data class MapTopology(
    val adjacency: Map<Int, Set<Int>>,
    val junctionNodeIds: Set<Int>,
    val deadEndNodeIds: Set<Int>,
    val nodeDegrees: Map<Int, Int>
)

/**
 * Computes corridor graph topology (degrees, 3+ branch junctions, and degree-1 dead ends).
 */
fun analyzeMapTopology(
    nodes: List<MapNode>,
    segments: List<PathSegment>
): MapTopology {
    val adjacency = mutableMapOf<Int, MutableSet<Int>>()
    nodes.forEach { adjacency.getOrPut(it.id) { mutableSetOf() } }

    for (segment in segments) {
        if (segment.startNodeId == segment.endNodeId) continue
        adjacency.getOrPut(segment.startNodeId) { mutableSetOf() }.add(segment.endNodeId)
        adjacency.getOrPut(segment.endNodeId) { mutableSetOf() }.add(segment.startNodeId)
    }

    val degrees = adjacency.mapValues { it.value.size }
    val junctions = degrees.filterValues { it >= 3 }.keys
    val deadEnds = degrees.filterValues { it == 1 }.keys

    return MapTopology(
        adjacency = adjacency,
        junctionNodeIds = junctions,
        deadEndNodeIds = deadEnds,
        nodeDegrees = degrees
    )
}

/**
 * Computes the oriented 2D room footprint and door point flush against the corridor edge.
 */
fun computeRoomGeometry(
    node: BuildingNode,
    corridorWidthMeters: Float = IndoorMap.DEFAULT_CORRIDOR_WIDTH_METERS
): RoomGeometry {
    val size = node.roomSize ?: RoomSize.MEDIUM
    val side = node.side ?: CorridorSide.RIGHT

    val forward = Vector2D(
        x = sin(node.rotationRadians),
        z = cos(node.rotationRadians)
    ).normalized()

    // In 2D floor space (+X right, +Z forward/up):
    // RIGHT perpendicular = (forward.z, -forward.x)
    // LEFT perpendicular  = (-forward.z, forward.x)
    val sideNormal = if (side == CorridorSide.RIGHT) {
        Vector2D(forward.z, -forward.x)
    } else {
        Vector2D(-forward.z, forward.x)
    }

    val halfCorridor = corridorWidthMeters / 2f
    val halfWidth = size.widthMeters / 2f
    val halfDepth = size.depthMeters / 2f

    val anchor = Vector2D(node.x, node.z)
    val doorPoint = anchor + sideNormal * halfCorridor
    val center = doorPoint + sideNormal * halfDepth

    val c0 = center - forward * halfWidth - sideNormal * halfDepth
    val c1 = center + forward * halfWidth - sideNormal * halfDepth
    val c2 = center + forward * halfWidth + sideNormal * halfDepth
    val c3 = center - forward * halfWidth + sideNormal * halfDepth

    return RoomGeometry(
        node = node,
        center = center,
        doorPoint = doorPoint,
        corners = listOf(c0, c1, c2, c3),
        forward = forward,
        sideNormal = sideNormal
    )
}

/**
 * Canonical navigation-graph key for a corridor [MapNode].
 */
fun corridorNodeKey(nodeId: Int): String = "corridor-$nodeId"

/**
 * Builds a unified, deduplicated navigation graph combining:
 * - Existing semantic edges (e.g., Room <-> Door),
 * - Corridor segment edges (corridor-start <-> corridor-end),
 * - Attachment edges linking doors and non-room building nodes to their nearest corridor node,
 * - Cross-floor edges for stairs/elevators that specify [BuildingNode.connectedNodeId].
 */
fun buildUnifiedNavigationEdges(
    nodes: List<MapNode>,
    segments: List<PathSegment>,
    buildingNodes: List<BuildingNode>,
    existingEdges: List<NavigationEdge> = emptyList()
): List<NavigationEdge> {
    val result = mutableListOf<NavigationEdge>()
    val seenPairs = mutableSetOf<Pair<String, String>>()

    fun addEdgeIfNew(edge: NavigationEdge) {
        if (edge.fromNodeId == edge.toNodeId) return
        val key = if (edge.fromNodeId <= edge.toNodeId) {
            edge.fromNodeId to edge.toNodeId
        } else {
            edge.toNodeId to edge.fromNodeId
        }
        if (seenPairs.add(key)) {
            result.add(edge)
        }
    }

    val buildingNodeIds = buildingNodes.map { it.id }.toSet()
    val corridorKeys = nodes.map { corridorNodeKey(it.id) }.toSet()
    val validKnownIds = buildingNodeIds + corridorKeys

    // 1. Preserve valid existing edges (including external floor node links)
    for (edge in existingEdges) {
        val fromKnown = edge.fromNodeId in validKnownIds
        val toKnown = edge.toNodeId in validKnownIds
        val isCrossFloorLink = fromKnown && buildingNodes.any {
            it.id == edge.fromNodeId && it.connectedNodeId == edge.toNodeId
        }
        if ((fromKnown && toKnown) || isCrossFloorLink) {
            addEdgeIfNew(edge)
        }
    }

    // 2. Corridor segment edges
    for (segment in segments) {
        addEdgeIfNew(
            NavigationEdge(
                id = "seg-${segment.id}",
                fromNodeId = corridorNodeKey(segment.startNodeId),
                toNodeId = corridorNodeKey(segment.endNodeId),
                distanceMeters = segment.distanceMeters,
                bidirectional = true,
                accessible = true
            )
        )
    }

    // Helper to locate nearest corridor MapNode to a 2D point
    fun nearestCorridorNode(x: Float, z: Float): Pair<MapNode, Float>? {
        var best: MapNode? = null
        var bestDist = Float.MAX_VALUE
        for (mapNode in nodes) {
            val d = Vector2D(mapNode.x - x, mapNode.z - z).length
            if (d < bestDist) {
                bestDist = d
                best = mapNode
            }
        }
        return best?.let { it to bestDist }
    }

    val roomIds = buildingNodes
        .filter { it.type == SemanticNodeType.ROOM }
        .map { it.id }
        .toSet()

    // 3. Ensure room <-> door edges and attach doors & semantic nodes to nearest corridor node
    for (bNode in buildingNodes) {
        when (bNode.type) {
            SemanticNodeType.ROOM -> {
                val roomDoor = buildingNodes.firstOrNull {
                    it.type == SemanticNodeType.DOOR && it.connectedNodeId == bNode.id
                }
                if (roomDoor != null) {
                    val roomGeom = computeRoomGeometry(bNode)
                    val dist = (roomGeom.center - Vector2D(roomDoor.x, roomDoor.z)).length
                    addEdgeIfNew(
                        NavigationEdge(
                            fromNodeId = bNode.id,
                            toNodeId = roomDoor.id,
                            distanceMeters = dist,
                            bidirectional = true,
                            accessible = true
                        )
                    )
                }
            }

            SemanticNodeType.DOOR -> {
                nearestCorridorNode(bNode.x, bNode.z)?.let { (corridorNode, dist) ->
                    addEdgeIfNew(
                        NavigationEdge(
                            fromNodeId = bNode.id,
                            toNodeId = corridorNodeKey(corridorNode.id),
                            distanceMeters = dist,
                            bidirectional = true,
                            accessible = true
                        )
                    )
                }
                // Standalone door linked to a room
                val linkedRoomId = bNode.connectedNodeId
                if (linkedRoomId != null && linkedRoomId in roomIds) {
                    val room = buildingNodes.first { it.id == linkedRoomId }
                    val dist = Vector2D(room.x - bNode.x, room.z - bNode.z).length
                    addEdgeIfNew(
                        NavigationEdge(
                            fromNodeId = linkedRoomId,
                            toNodeId = bNode.id,
                            distanceMeters = dist,
                            bidirectional = true,
                            accessible = true
                        )
                    )
                }
            }

            SemanticNodeType.STAIRS, SemanticNodeType.ELEVATOR -> {
                val isAccessible = bNode.type == SemanticNodeType.ELEVATOR
                nearestCorridorNode(bNode.x, bNode.z)?.let { (corridorNode, dist) ->
                    addEdgeIfNew(
                        NavigationEdge(
                            fromNodeId = bNode.id,
                            toNodeId = corridorNodeKey(corridorNode.id),
                            distanceMeters = dist,
                            bidirectional = true,
                            accessible = isAccessible
                        )
                    )
                }
                bNode.connectedNodeId?.takeIf { it.isNotBlank() }?.let { targetNodeId ->
                    addEdgeIfNew(
                        NavigationEdge(
                            fromNodeId = bNode.id,
                            toNodeId = targetNodeId,
                            distanceMeters = 0f,
                            bidirectional = true,
                            accessible = isAccessible
                        )
                    )
                }
            }

            else -> {
                // JUNCTION, POI, ENTRANCE, EXIT
                nearestCorridorNode(bNode.x, bNode.z)?.let { (corridorNode, dist) ->
                    addEdgeIfNew(
                        NavigationEdge(
                            fromNodeId = bNode.id,
                            toNodeId = corridorNodeKey(corridorNode.id),
                            distanceMeters = dist,
                            bidirectional = true,
                            accessible = true
                        )
                    )
                }
            }
        }
    }

    return result
}

/**
 * Resolves a human-readable floor label for [floorId] from [availableFloors],
 * falling back to a compact "F#" label when the target floor map is not yet saved.
 */
fun resolveFloorLabel(
    floorId: String,
    availableFloors: List<IndoorMap>
): String {
    val matched = availableFloors.firstOrNull { it.floorId == floorId }
    if (matched != null && matched.floorLabel.isNotBlank()) {
        return matched.floorLabel
    }
    val num = floorId.removePrefix("floor-").toIntOrNull()
    return when {
        num == null -> floorId
        num == 0 -> "Ground Floor"
        num < 0 -> "Basement ${-num}"
        else -> "Floor $num"
    }
}

/**
 * Finds another saved floor map sharing the same (buildingId, floorId) as [candidate].
 */
fun findConflictingFloorMap(
    maps: List<IndoorMap>,
    candidate: IndoorMap
): IndoorMap? = maps.firstOrNull {
    it.id != candidate.id &&
        it.buildingId == candidate.buildingId &&
        it.floorId == candidate.floorId
}

/**
 * Safely clears matching reverse STAIRS/ELEVATOR connection(s) on [targetMap]
 * that point back to [sourceNodeId] on [sourceFloorId].
 *
 * - Preserves all unrelated floor connections and corridor/room edges.
 * - Returns [targetMap] unchanged if no matching reverse connection exists
 *   (e.g., missing or already-deleted target connector).
 */
fun clearReverseConnectorLink(
    targetMap: IndoorMap,
    sourceNodeId: String,
    sourceFloorId: String,
    expectedTargetNodeId: String? = null
): IndoorMap {
    val matchedIds = mutableSetOf<String>()
    val updatedNodes = targetMap.buildingNodes.map { node ->
        val isVertical = node.type == SemanticNodeType.STAIRS || node.type == SemanticNodeType.ELEVATOR
        val pointsBackToSource = node.connectedNodeId == sourceNodeId
        val matchesExpectedId = expectedTargetNodeId == null || node.id == expectedTargetNodeId
        val matchesFloor = node.connectedFloorId == null || node.connectedFloorId == sourceFloorId

        if (isVertical && pointsBackToSource && matchesExpectedId && matchesFloor) {
            matchedIds.add(node.id)
            node.copy(connectedFloorId = null, connectedNodeId = null)
        } else {
            node
        }
    }

    if (matchedIds.isEmpty()) {
        return targetMap
    }

    val cleanedEdges = targetMap.navigationEdges.filterNot { edge ->
        (edge.fromNodeId in matchedIds && edge.toNodeId == sourceNodeId) ||
            (edge.toNodeId in matchedIds && edge.fromNodeId == sourceNodeId)
    }

    val rebuiltEdges = buildUnifiedNavigationEdges(
        nodes = targetMap.nodes,
        segments = targetMap.segments,
        buildingNodes = updatedNodes,
        existingEdges = cleanedEdges
    )

    return targetMap.copy(
        buildingNodes = updatedNodes,
        navigationEdges = rebuiltEdges
    )
}

/**
 * Shared summary counts for consistent display across MapResultScreen and SavedMapsScreen.
 */
data class MapSummaryCounts(
    val corridors: Int,
    val rooms: Int,
    val doors: Int,
    val junctions: Int,
    val verticalConnectors: Int,
    val deadEnds: Int
)

/**
 * Represents a complete indoor floor map.
 *
 * The original path-based data is retained.
 * Semantic building nodes and navigation edges are additional data.
 */
data class IndoorMap(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val nodes: List<MapNode>,
    val segments: List<PathSegment>,
    val totalDistanceMeters: Float,
    val directDistanceMeters: Float,
    val buildingId: String = DEFAULT_BUILDING_ID,
    val floorId: String = DEFAULT_FLOOR_ID,
    val floorLabel: String = DEFAULT_FLOOR_LABEL,
    val floorNumber: Int = DEFAULT_FLOOR_NUMBER,
    val buildingNodes: List<BuildingNode> = emptyList(),
    val navigationEdges: List<NavigationEdge> = emptyList()
) {
    /**
     * Derives junctions (3+ corridor branches) and dead ends (degree 1 endpoints).
     */
    fun analyzeTopology(): MapTopology = analyzeMapTopology(nodes, segments)

    /**
     * Computes consistent feature and topology summary counts for UI display.
     * Entrance (START) and regular Exit (END) nodes are excluded from deadEnds
     * unless explicitly marked "Dead End".
     */
    fun summaryCounts(): MapSummaryCounts {
        val topology = analyzeTopology()
        val rooms = buildingNodes.count { it.type == SemanticNodeType.ROOM }
        val doors = buildingNodes.count { it.type == SemanticNodeType.DOOR }
        val vertical = buildingNodes.count {
            it.type == SemanticNodeType.STAIRS || it.type == SemanticNodeType.ELEVATOR
        }
        val junctions = maxOf(
            topology.junctionNodeIds.size,
            buildingNodes.count { it.type == SemanticNodeType.JUNCTION }
        )
        val deadEnds = nodes.count {
            it.id in topology.deadEndNodeIds && (
                it.label.equals("Dead End", ignoreCase = true) ||
                    (it.type != NodeType.START && it.type != NodeType.END)
                )
        }
        return MapSummaryCounts(
            corridors = segments.size,
            rooms = rooms,
            doors = doors,
            junctions = junctions,
            verticalConnectors = vertical,
            deadEnds = deadEnds
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("createdAt", createdAt)
        put("totalDistanceMeters", totalDistanceMeters.toDouble())
        put("directDistanceMeters", directDistanceMeters.toDouble())

        put("buildingId", buildingId)
        put("floorId", floorId)
        put("floorLabel", floorLabel)
        put("floorNumber", floorNumber)

        val nodesArray = JSONArray()
        nodes.forEach {
            nodesArray.put(it.toJson())
        }
        put("nodes", nodesArray)

        val segmentsArray = JSONArray()
        segments.forEach {
            segmentsArray.put(it.toJson())
        }
        put("segments", segmentsArray)

        val buildingNodesArray = JSONArray()
        buildingNodes.forEach {
            buildingNodesArray.put(it.toJson())
        }
        put("buildingNodes", buildingNodesArray)

        val navigationEdgesArray = JSONArray()
        navigationEdges.forEach {
            navigationEdgesArray.put(it.toJson())
        }
        put("navigationEdges", navigationEdgesArray)
    }

    companion object {
        const val DEFAULT_BUILDING_ID = "building-default"
        const val DEFAULT_FLOOR_ID = "floor-1"
        const val DEFAULT_FLOOR_LABEL = "Floor 1"
        const val DEFAULT_FLOOR_NUMBER = 1
        const val DEFAULT_CORRIDOR_WIDTH_METERS = 2.4f

        fun fromJson(json: JSONObject): IndoorMap {
            val nodesArray = json.getJSONArray("nodes")
            val nodes = mutableListOf<MapNode>()

            for (i in 0 until nodesArray.length()) {
                nodes.add(
                    MapNode.fromJson(nodesArray.getJSONObject(i))
                )
            }

            val segmentsArray = json.getJSONArray("segments")
            val segments = mutableListOf<PathSegment>()

            for (i in 0 until segmentsArray.length()) {
                segments.add(
                    PathSegment.fromJson(
                        segmentsArray.getJSONObject(i)
                    )
                )
            }

            // Optional arrays keep older saved maps compatible.
            val buildingNodes = mutableListOf<BuildingNode>()
            val buildingNodesArray =
                json.optJSONArray("buildingNodes")

            if (buildingNodesArray != null) {
                for (i in 0 until buildingNodesArray.length()) {
                    buildingNodes.add(
                        BuildingNode.fromJson(
                            buildingNodesArray.getJSONObject(i)
                        )
                    )
                }
            }

            val navigationEdges = mutableListOf<NavigationEdge>()
            val navigationEdgesArray =
                json.optJSONArray("navigationEdges")

            if (navigationEdgesArray != null) {
                for (i in 0 until navigationEdgesArray.length()) {
                    navigationEdges.add(
                        NavigationEdge.fromJson(
                            navigationEdgesArray.getJSONObject(i)
                        )
                    )
                }
            }

            val floorId = json.optString("floorId", DEFAULT_FLOOR_ID)
            val inferredNumber = floorId
                .removePrefix("floor-")
                .toIntOrNull()
                ?: DEFAULT_FLOOR_NUMBER
            val floorNumber = json.optInt("floorNumber", inferredNumber)
            val floorLabel = json.optString("floorLabel", "Floor $floorNumber")

            return IndoorMap(
                id = json.getString("id"),
                name = json.getString("name"),
                createdAt = json.optLong(
                    "createdAt",
                    System.currentTimeMillis()
                ),
                nodes = nodes,
                segments = segments,
                totalDistanceMeters = json.getDouble(
                    "totalDistanceMeters"
                ).toFloat(),
                directDistanceMeters = json.getDouble(
                    "directDistanceMeters"
                ).toFloat(),
                buildingId = json.optString(
                    "buildingId", DEFAULT_BUILDING_ID
                ),
                floorId = floorId,
                floorLabel = floorLabel,
                floorNumber = floorNumber,
                buildingNodes = buildingNodes,
                navigationEdges = navigationEdges
            )
        }
    }
}
