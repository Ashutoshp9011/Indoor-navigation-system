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
 * A point in the 2D indoor map coordinate system (in meters).
 * (0, 0) is the starting position / entrance established at START.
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
 * A straight path segment connecting two nodes with accumulated distance in meters.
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
 * Represents a complete indoor floor-plan navigation map created from ARCore tracking.
 */
data class IndoorMap(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val nodes: List<MapNode>,
    val segments: List<PathSegment>,
    val totalDistanceMeters: Float,
    val directDistanceMeters: Float
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("createdAt", createdAt)
        put("totalDistanceMeters", totalDistanceMeters.toDouble())
        put("directDistanceMeters", directDistanceMeters.toDouble())

        val nodesArray = JSONArray()
        nodes.forEach { nodesArray.put(it.toJson()) }
        put("nodes", nodesArray)

        val segmentsArray = JSONArray()
        segments.forEach { segmentsArray.put(it.toJson()) }
        put("segments", segmentsArray)
    }

    companion object {
        fun fromJson(json: JSONObject): IndoorMap {
            val nodesArray = json.getJSONArray("nodes")
            val nodes = mutableListOf<MapNode>()
            for (i in 0 until nodesArray.length()) {
                nodes.add(MapNode.fromJson(nodesArray.getJSONObject(i)))
            }

            val segmentsArray = json.getJSONArray("segments")
            val segments = mutableListOf<PathSegment>()
            for (i in 0 until segmentsArray.length()) {
                segments.add(PathSegment.fromJson(segmentsArray.getJSONObject(i)))
            }

            return IndoorMap(
                id = json.getString("id"),
                name = json.getString("name"),
                createdAt = json.optLong("createdAt", System.currentTimeMillis()),
                nodes = nodes,
                segments = segments,
                totalDistanceMeters = json.getDouble("totalDistanceMeters").toFloat(),
                directDistanceMeters = json.getDouble("directDistanceMeters").toFloat()
            )
        }
    }
}
