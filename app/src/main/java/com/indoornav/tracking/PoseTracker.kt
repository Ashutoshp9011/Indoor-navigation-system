package com.indoornav.tracking

import android.app.Activity
import com.google.ar.core.Frame
import com.indoornav.data.IndoorMap
import com.indoornav.data.MapNode
import com.indoornav.data.NodeType
import com.indoornav.data.PathSegment
import com.indoornav.data.Pose
import com.indoornav.data.TrackingConfig
import com.indoornav.data.Vector2D
import com.indoornav.mapping.IndoorMapEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.indoornav.data.BuildingNode
import com.indoornav.data.CorridorSide
import com.indoornav.data.NavigationEdge
import com.indoornav.data.RoomSize
import com.indoornav.data.SemanticNodeType

enum class TrackingStatus {
    IDLE,
    TRACKING,
    PAUSED,
    ERROR
}

data class TrackerUiState(
    val trackingStatus: TrackingStatus = TrackingStatus.IDLE,
    val statusMessage: String? = null,
    val isMapping: Boolean = false,
    val isPaused: Boolean = false,
    val pauseMessage: String? = null,
    val currentSegmentDistance: Float = 0f,
    val totalPathDistance: Float = 0f,
    val directDistance: Float = 0f,
    val currentPosition: Vector2D = Vector2D.ZERO,
    val currentHeading: Vector2D = Vector2D.FORWARD,
    val buildingId: String = IndoorMap.DEFAULT_BUILDING_ID,
    val floorId: String = IndoorMap.DEFAULT_FLOOR_ID,
    val floorLabel: String = IndoorMap.DEFAULT_FLOOR_LABEL,
    val floorNumber: Int = IndoorMap.DEFAULT_FLOOR_NUMBER,
    val currentAnchorNodeId: Int? = null,
    val nodes: List<MapNode> = emptyList(),
    val segments: List<PathSegment> = emptyList(),
    val buildingNodes: List<BuildingNode> = emptyList(),
    val navigationEdges: List<NavigationEdge> = emptyList(),
    val completedMap: IndoorMap? = null,
    val latestPose: Pose? = null
)

/**
 * Coordinates ARCore camera frames, pose extraction, and the IndoorMapEngine.
 * Exposes a clean reactive StateFlow consumed by the UI layer.
 */
class PoseTracker(
    activity: Activity,
    private val config: TrackingConfig = TrackingConfig()
) {
    private val sessionManager = ARCoreSessionManager(activity)
    val mapEngine = IndoorMapEngine(config)

    private val _state = MutableStateFlow(TrackerUiState())
    val state: StateFlow<TrackerUiState> = _state.asStateFlow()

    private var latestPose: Pose? = null

    fun start(): Boolean {
        val created = sessionManager.tryCreateSession()
        if (created) sessionManager.resume()
        return created
    }

    fun pause() = sessionManager.pause()

    fun stop() {
        sessionManager.close()
        mapEngine.reset()
        latestPose = null
        _state.value = TrackerUiState()
    }

    fun setCameraTextureName(textureId: Int) = sessionManager.setCameraTextureName(textureId)

    /**
     * Called by CameraGLSurfaceView on each draw frame.
     */
    fun onFrame(): Frame? {
        val frame = sessionManager.updateFrame() ?: run {
            _state.value = _state.value.copy(
                trackingStatus = TrackingStatus.ERROR,
                statusMessage = "No camera frame available"
            )
            return null
        }

        when (val result = sessionManager.extractPose(frame)) {
            is ARCoreSessionManager.TrackingResult.Tracking -> {
                val pose = result.pose
                latestPose = pose
                mapEngine.onPoseUpdate(pose)
                syncState(TrackingStatus.TRACKING, null)
            }
            is ARCoreSessionManager.TrackingResult.Paused -> {
                mapEngine.onTrackingPaused(result.userMessage)
                syncState(TrackingStatus.PAUSED, result.userMessage)
            }
            is ARCoreSessionManager.TrackingResult.Stopped -> {
                syncState(TrackingStatus.PAUSED, "Tracking stopped")
            }
            is ARCoreSessionManager.TrackingResult.SessionError -> {
                syncState(TrackingStatus.ERROR, result.message)
            }
        }

        return frame
    }

    /**
     * Starts the mapping session when the user presses START.
     * Uses the current ARCore camera pose as origin (0, 0).
     */
    fun startMapping(): Boolean {
        val pose = latestPose ?: return false
        mapEngine.startMapping(pose)
        syncState(TrackingStatus.TRACKING, null)
        return true
    }

    /**
     * User pressed LEFT turn button.
     */
    fun turnLeft() {
        mapEngine.onTurn(NodeType.TURN_LEFT, latestPose)
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
    }

    /**
     * User pressed RIGHT turn button.
     */
    fun turnRight() {
        mapEngine.onTurn(NodeType.TURN_RIGHT, latestPose)
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
    }

    /**
     * Sets the active building and floor metadata for this mapping session.
     */
    fun setFloorInfo(
        buildingId: String,
        floorId: String,
        floorLabel: String,
        floorNumber: Int
    ) {
        mapEngine.setFloorInfo(buildingId, floorId, floorLabel, floorNumber)
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
    }

    /**
     * Branches a new corridor from an existing map node (e.g., a junction).
     */
    fun branchFromNode(nodeId: Int): Boolean {
        val branched = mapEngine.branchFromNode(nodeId, latestPose)
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
        return branched
    }

    /**
     * Connects the current corridor anchor to an existing corridor node (loop / T-join).
     */
    fun connectToNode(targetNodeId: Int): Boolean {
        val connected = mapEngine.connectToNode(targetNodeId, latestPose)
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
        return connected
    }

    /**
     * Adds a semantic building node at the current mapped position.
     */
    fun addBuildingNode(
        name: String,
        type: SemanticNodeType,
        side: CorridorSide? = null,
        roomSize: RoomSize? = null,
        connectedFloorId: String? = null,
        connectedNodeId: String? = null
    ): BuildingNode? {
        val node = mapEngine.addBuildingNode(
            name = name,
            type = type,
            side = side,
            roomSize = roomSize,
            connectedFloorId = connectedFloorId,
            connectedNodeId = connectedNodeId
        )

        syncState(_state.value.trackingStatus, _state.value.statusMessage)
        return node
    }

    /**
     * Updates an existing semantic building node.
     */
    fun updateBuildingNode(
        nodeId: String,
        name: String? = null,
        side: CorridorSide? = null,
        roomSize: RoomSize? = null,
        connectedFloorId: String? = null,
        connectedNodeId: String? = null,
        updateConnectedFloor: Boolean = false,
        updateConnectedNode: Boolean = false
    ): BuildingNode? {
        val updated = mapEngine.updateBuildingNode(
            nodeId = nodeId,
            name = name,
            side = side,
            roomSize = roomSize,
            connectedFloorId = connectedFloorId,
            connectedNodeId = connectedNodeId,
            updateConnectedFloor = updateConnectedFloor,
            updateConnectedNode = updateConnectedNode
        )
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
        return updated
    }

    /**
     * Removes a semantic building node (and any linked auto-generated room door).
     */
    fun removeBuildingNode(nodeId: String): Boolean {
        val removed = mapEngine.removeBuildingNode(nodeId)
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
        return removed
    }

    /**
     * User pressed FINISH button.
     */
    fun finishMapping(mapName: String = "Indoor Map"): IndoorMap? {
        val result = mapEngine.finishMapping(latestPose, mapName)
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
        return result
    }

    fun resetMapping() {
        mapEngine.reset()
        syncState(_state.value.trackingStatus, _state.value.statusMessage)
    }

    private fun syncState(trackingStatus: TrackingStatus, statusMessage: String?) {
        val engineState = mapEngine.state.value
        _state.value = TrackerUiState(
            trackingStatus = trackingStatus,
            statusMessage = statusMessage,
            isMapping = engineState.isMapping,
            isPaused = engineState.isPaused,
            pauseMessage = engineState.pauseMessage,
            currentSegmentDistance = engineState.currentSegmentDistance,
            totalPathDistance = engineState.totalPathDistance,
            directDistance = engineState.directDistance,
            currentPosition = engineState.currentPosition,
            currentHeading = engineState.currentHeading,
            buildingId = engineState.buildingId,
            floorId = engineState.floorId,
            floorLabel = engineState.floorLabel,
            floorNumber = engineState.floorNumber,
            currentAnchorNodeId = engineState.currentAnchorNodeId,
            nodes = engineState.nodes,
            segments = engineState.segments,
            buildingNodes = engineState.buildingNodes,
            navigationEdges = engineState.navigationEdges,
            completedMap = engineState.completedMap,
            latestPose = latestPose
        )
    }
}
