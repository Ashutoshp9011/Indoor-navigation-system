package com.indoornav.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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
 * For a ROOM, x and z represent its center position.
 * side identifies which side of the corridor it belongs to.
 * rotationRadians stores its alignment with the corridor.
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
    val floorId: String = "floor-1"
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
    }

    companion object {
        fun fromJson(json: JSONObject): BuildingNode {
            val sideValue = json.optString("side", "")
            val sizeValue = json.optString("roomSize", "")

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
                floorId = json.optString("floorId", "floor-1")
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
    val buildingId: String = "building-default",
    val floorId: String = "floor-1",
    val buildingNodes: List<BuildingNode> = emptyList(),
    val navigationEdges: List<NavigationEdge> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("createdAt", createdAt)
        put("totalDistanceMeters", totalDistanceMeters.toDouble())
        put("directDistanceMeters", directDistanceMeters.toDouble())

        put("buildingId", buildingId)
        put("floorId", floorId)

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
                    "buildingId", "building-default"
                ),
                floorId = json.optString(
                    "floorId", "floor-1"
                ),
                buildingNodes = buildingNodes,
                navigationEdges = navigationEdges
            )
        }
    }
}
