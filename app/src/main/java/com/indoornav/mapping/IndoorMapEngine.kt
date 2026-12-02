package com.indoornav.mapping

import com.indoornav.data.IndoorMap
import com.indoornav.data.MapNode
import com.indoornav.data.NodeType
import com.indoornav.data.PathSegment
import com.indoornav.data.Pose
import com.indoornav.data.TrackingConfig
import com.indoornav.data.Vector2D
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import com.indoornav.data.BuildingNode
import com.indoornav.data.CorridorSide
import com.indoornav.data.SemanticNodeType
import com.indoornav.data.RoomSize

/**
 * State exposed by the IndoorMapEngine to ViewModels and UI.
 */
data class MappingEngineState(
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
    val completedMap: IndoorMap? = null

)

/**
 * Core indoor mapping engine that transforms ARCore Camera Poses into
 * a 2D floor-plan navigation map.
 *
 * Requirements implemented:
 * 1. Tracking solely via ARCore camera pose translation (6DoF).
 * 2. Horizontal floor plane movement (discards delta Y).
 * 3. Dot product projection of movement onto active walking direction vector.
 * 4. Signed forward/backward movement (forward +, backward -, sideways 0, rotation 0).
 * 5. Noise filtering deadband (configurable via TrackingConfig).
 * 6. Turn handling (LEFT / RIGHT creates turn node, updates heading, resets segment distance).
 * 7. Pause/resume handling without sudden jumps.
 * 8. Calculation of path distance vs straight-line direct distance.
 */
class IndoorMapEngine(
    private val config: TrackingConfig = TrackingConfig()
) {
    private val _state = MutableStateFlow(MappingEngineState())
    val state: StateFlow<MappingEngineState> = _state.asStateFlow()

    private var originPose: Pose? = null
    private var lastPose: Pose? = null

    // Horizontal forward direction in ARCore world coordinates at START
    private var initialWorldHeading: Vector2D = Vector2D.FORWARD

    // Active segment direction in ARCore world coordinates
    private var activeWorldDirection: Vector2D = Vector2D.FORWARD

    // Active segment direction in 2D map coordinates
    private var activeMapDirection: Vector2D = Vector2D.FORWARD

    private var currentSegmentStartNode: MapNode? = null
    private var activeSegmentDistance: Float = 0f
    private var completedPathDistance: Float = 0f

    private val nodesList = mutableListOf<MapNode>()
    private val segmentsList = mutableListOf<PathSegment>()

    private val buildingNodesList = mutableListOf<BuildingNode>()

    private var wasPaused = false

    /**
     * Starts a new mapping session using the current camera pose as the origin.
     */
    fun startMapping(initialPose: Pose) {
        reset()

        originPose = initialPose
        lastPose = initialPose

        // Save initial horizontal forward direction of the camera
        initialWorldHeading = initialPose.horizontalForward()
        activeWorldDirection = initialWorldHeading

        // In the 2D map coordinate system, initial forward is along +Z (or up)
        activeMapDirection = Vector2D(0f, 1f)

        // Node 0: Entrance at (0, 0)
        val entranceNode = MapNode(
            id = 0,
            x = 0f,
            z = 0f,
            type = NodeType.START,
            label = "Entrance"
        )
        nodesList.add(entranceNode)
        currentSegmentStartNode = entranceNode

        activeSegmentDistance = 0f
        completedPathDistance = 0f
        wasPaused = false

        updateState(isMapping = true, isPaused = false, pauseMessage = null)
    }

    /**
     * Continuous update on every camera frame when ARCore is tracking.
     */
    fun onPoseUpdate(currentPose: Pose) {
        if (!_state.value.isMapping) return

        val previous = lastPose ?: run {
            lastPose = currentPose
            return
        }

        // If tracking was paused, resume safely without jumping across the gap
        if (wasPaused) {
            wasPaused = false
            lastPose = currentPose
            updateState(isPaused = false, pauseMessage = null)
            return
        }

        // Horizontal displacement on floor plane: ignore delta Y
        val deltaX = currentPose.x - previous.x
        val deltaZ = currentPose.z - previous.z
        val horizontalMovement = Vector2D(deltaX, deltaZ)

        // Reject sudden teleport / relocalization jumps
        if (horizontalMovement.length > config.maxSingleFrameJumpMeters) {
            lastPose = currentPose
            return
        }

        // Project movement onto the currently active walking direction vector using dot product
        // signedMovement = dot(movement, segmentDirection)
        val signedMovement = horizontalMovement.dot(activeWorldDirection)

        // Deadband filtering: ignore sub-threshold micro-jitter
        if (abs(signedMovement) < config.positionNoiseThresholdMeters) {
            // Keep lastPose timestamp fresh without adding distance
            return
        }

        // Accumulate segment distance (clamped to at least 0 to prevent negative segments)
        activeSegmentDistance = max(0f, activeSegmentDistance + signedMovement)
        lastPose = currentPose

        // Update live position and state
        updateState(isPaused = false, pauseMessage = null)
    }

    /**
     * Called when ARCore tracking is paused (e.g. insufficient light or fast movement).
     */
    fun onTrackingPaused(userMessage: String) {
        if (!_state.value.isMapping) return
        wasPaused = true
        updateState(isPaused = true, pauseMessage = userMessage)
    }

    /**
     * Called when the user confirms a turn by pressing LEFT or RIGHT.
     *
     * 1. Stops accumulating the previous segment.
     * 2. Stores the completed segment.
     * 3. Creates a turn node at the current position.
     * 4. Derives the new horizontal direction from the camera orientation at this moment.
     * 5. Starts a new segment and resets segment distance to 0.00 m.
     */
    fun onTurn(turnType: NodeType, currentPose: Pose?) {
        if (!_state.value.isMapping) return
        val startNode = currentSegmentStartNode ?: return

        // Compute end coordinates of current segment in the 2D map
        val currentMapPos = computeCurrentMapPosition()
        val nextNodeId = nodesList.size

        // 1 & 2: Store completed segment
        val segment = PathSegment(
            id = segmentsList.size,
            startNodeId = startNode.id,
            endNodeId = nextNodeId,
            distanceMeters = activeSegmentDistance,
            directionRadians = activeMapDirection.angleRadians()
        )
        segmentsList.add(segment)
        completedPathDistance += activeSegmentDistance

        // 3: Create turn node
        val turnLabel = if (turnType == NodeType.TURN_LEFT) "Left Turn" else "Right Turn"
        val turnNode = MapNode(
            id = nextNodeId,
            x = currentMapPos.x,
            z = currentMapPos.z,
            type = turnType,
            label = turnLabel
        )
        nodesList.add(turnNode)
        currentSegmentStartNode = turnNode

        // 4: Determine new horizontal direction from camera orientation at this moment
        val pose = currentPose ?: lastPose
        if (pose != null) {
            val currentCamHeading = pose.horizontalForward()
            activeWorldDirection = currentCamHeading

            // Change of basis: map camera heading relative to initial heading frame
            // where initial heading maps to (0, 1) and right turn maps to (1, 0)
            val rightComponent = -currentCamHeading.x * initialWorldHeading.z + currentCamHeading.z * initialWorldHeading.x
            val forwardComponent = currentCamHeading.x * initialWorldHeading.x + currentCamHeading.z * initialWorldHeading.z
            activeMapDirection = Vector2D(rightComponent, forwardComponent).normalized()
            lastPose = pose
        }

        // 5: Reset segment distance for new segment
        activeSegmentDistance = 0f

        updateState(isPaused = false, pauseMessage = null)
    }

    /**
     * Adds a semantic node at the current mapped position.
     *
     * For rooms, side and size are required.
     * The saved position is the corridor attachment position.
     * Room geometry can be offset from this position later,
     * once corridor width is known.
     */
    fun addBuildingNode(
        name: String,
        type: SemanticNodeType,
        side: CorridorSide? = null,
        roomSize: RoomSize? = null
    ): BuildingNode? {

        if (!_state.value.isMapping) return null
        if (name.isBlank()) return null

        // Rooms must have a side and a size.
        if (type == SemanticNodeType.ROOM) {
            if (side == null || roomSize == null) return null
        }

        val position = computeCurrentMapPosition()

        val buildingNode = BuildingNode(
            name = name.trim(),
            type = type,
            x = position.x,
            z = position.z,
            side = side,
            roomSize = roomSize,
            rotationRadians = activeMapDirection.angleRadians()
        )

        buildingNodesList.add(buildingNode)

        updateState(
            isPaused = _state.value.isPaused,
            pauseMessage = _state.value.pauseMessage
        )

        return buildingNode
    }

    /**
     * Called when the user presses FINISH.
     * Stops tracking, creates final END node, finalizes the last segment,
     * and returns the completed IndoorMap.
     */
    fun finishMapping(finalPose: Pose?, mapName: String = "Indoor Map"): IndoorMap? {
        if (!_state.value.isMapping) return null
        val startNode = currentSegmentStartNode ?: return null

        val currentMapPos = computeCurrentMapPosition()
        val nextNodeId = nodesList.size

        // Finalize last segment
        val finalSegment = PathSegment(
            id = segmentsList.size,
            startNodeId = startNode.id,
            endNodeId = nextNodeId,
            distanceMeters = activeSegmentDistance,
            directionRadians = activeMapDirection.angleRadians()
        )
        segmentsList.add(finalSegment)
        completedPathDistance += activeSegmentDistance

        // Create END node
        val endNode = MapNode(
            id = nextNodeId,
            x = currentMapPos.x,
            z = currentMapPos.z,
            type = NodeType.END,
            label = "Exit"
        )
        nodesList.add(endNode)

        val directDist = currentMapPos.length
        val totalDist = completedPathDistance

        val indoorMap = IndoorMap(
            name = mapName.ifBlank { "Indoor Map" },
            nodes = nodesList.toList(),
            segments = segmentsList.toList(),
            totalDistanceMeters = totalDist,
            directDistanceMeters = directDist
        )

        _state.value = _state.value.copy(
            isMapping = false,
            currentSegmentDistance = 0f,
            totalPathDistance = totalDist,
            directDistance = directDist,
            currentPosition = currentMapPos,
            nodes = nodesList.toList(),
            segments = segmentsList.toList(),
            completedMap = indoorMap
        )

        return indoorMap
    }

    fun reset() {
        originPose = null
        lastPose = null
        activeSegmentDistance = 0f
        completedPathDistance = 0f
        nodesList.clear()
        segmentsList.clear()
        currentSegmentStartNode = null
        wasPaused = false
        _state.value = MappingEngineState()
        nodesList.clear()
        segmentsList.clear()
    }

    /**
     * Computes the current 2D coordinate on the floor plan by projecting
     * accumulated segment distance from the start node along the active map direction.
     */
    private fun computeCurrentMapPosition(): Vector2D {

        val startNode = currentSegmentStartNode ?: return Vector2D.ZERO
        return Vector2D(
            x = startNode.x + activeSegmentDistance * activeMapDirection.x,
            z = startNode.z + activeSegmentDistance * activeMapDirection.z
        )
    }

    private fun updateState(isMapping: Boolean = _state.value.isMapping, isPaused: Boolean, pauseMessage: String?) {
        val currentPos = computeCurrentMapPosition()
        val totalDist = completedPathDistance + activeSegmentDistance
        val directDist = currentPos.length
        val buildingNodes: List<BuildingNode> = emptyList()

        _state.value = MappingEngineState(
            buildingNodes = buildingNodesList.toList(),
            isMapping = isMapping,
            isPaused = isPaused,
            pauseMessage = pauseMessage,
            currentSegmentDistance = activeSegmentDistance,
            totalPathDistance = totalDist,
            directDistance = directDist,
            currentPosition = currentPos,
            currentHeading = activeMapDirection,
            nodes = nodesList.toList(),
            segments = segmentsList.toList(),
            completedMap = _state.value.completedMap

        )
    }
}
