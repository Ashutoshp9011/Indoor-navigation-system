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
    val nodes: List<MapNode> = emptyList(),
    val segments: List<PathSegment> = emptyList(),
    val buildingNodes: List<BuildingNode> = emptyList(),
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
     * User pressed FINISH button.
     */

    /**
     * Adds a semantic building node at the current mapped position.
     */
    fun addBuildingNode(
        name: String,
        type: SemanticNodeType,
        side: CorridorSide? = null,
        roomSize: RoomSize? = null
    ): BuildingNode? {

        val node = mapEngine.addBuildingNode(
            name = name,
            type = type,
            side = side,
            roomSize = roomSize
        )

        syncState(_state.value.trackingStatus, _state.value.statusMessage)

        return node
    }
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
            nodes = engineState.nodes,
            segments = engineState.segments,
            buildingNodes = engineState.buildingNodes,
            completedMap = engineState.completedMap,
            latestPose = latestPose
        )
    }
}
