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
import com.indoornav.data.NavigationEdge
import com.indoornav.data.SemanticNodeType
import com.indoornav.data.RoomSize
import com.indoornav.data.buildUnifiedNavigationEdges
import com.indoornav.data.computeRoomGeometry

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
    val buildingId: String = IndoorMap.DEFAULT_BUILDING_ID,
    val floorId: String = IndoorMap.DEFAULT_FLOOR_ID,
    val floorLabel: String = IndoorMap.DEFAULT_FLOOR_LABEL,
    val floorNumber: Int = IndoorMap.DEFAULT_FLOOR_NUMBER,
    val currentAnchorNodeId: Int? = null,
    val nodes: List<MapNode> = emptyList(),
    val segments: List<PathSegment> = emptyList(),
    val buildingNodes: List<BuildingNode> = emptyList(),
    val navigationEdges: List<NavigationEdge> = emptyList(),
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
    private val navigationEdgesList = mutableListOf<NavigationEdge>()

    private var activeBuildingId: String = IndoorMap.DEFAULT_BUILDING_ID
    private var activeFloorId: String = IndoorMap.DEFAULT_FLOOR_ID
    private var activeFloorLabel: String = IndoorMap.DEFAULT_FLOOR_LABEL
    private var activeFloorNumber: Int = IndoorMap.DEFAULT_FLOOR_NUMBER

    private var wasPaused = false
    private var lastActionWasConnect = false

    /**
     * Sets the active building and floor metadata for the current mapping session.
     */
    fun setFloorInfo(
        buildingId: String = activeBuildingId,
        floorId: String = activeFloorId,
        floorLabel: String = activeFloorLabel,
        floorNumber: Int = activeFloorNumber
    ) {
        activeBuildingId = buildingId.ifBlank { IndoorMap.DEFAULT_BUILDING_ID }
        activeFloorId = floorId.ifBlank { IndoorMap.DEFAULT_FLOOR_ID }
        activeFloorNumber = floorNumber
        activeFloorLabel = floorLabel.ifBlank { "Floor $floorNumber" }

        // Keep floorId in sync on already-placed nodes for this session
        for (i in buildingNodesList.indices) {
            if (buildingNodesList[i].floorId != activeFloorId) {
                buildingNodesList[i] = buildingNodesList[i].copy(floorId = activeFloorId)
            }
        }

        if (_state.value.isMapping || nodesList.isNotEmpty() || buildingNodesList.isNotEmpty()) {
            updateState(
                isPaused = _state.value.isPaused,
                pauseMessage = _state.value.pauseMessage
            )
        } else {
            _state.value = _state.value.copy(
                buildingId = activeBuildingId,
                floorId = activeFloorId,
                floorLabel = activeFloorLabel,
                floorNumber = activeFloorNumber
            )
        }
    }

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
        lastActionWasConnect = false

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
        if (activeSegmentDistance >= config.minSegmentDistanceMeters) {
            lastActionWasConnect = false
        }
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
        lastActionWasConnect = false

        updateState(isPaused = false, pauseMessage = null)
    }

    /**
     * Adds a semantic node at the current mapped position.
     *
     * For rooms, side and size are required.
     * A corresponding DOOR node and connecting NavigationEdge are automatically
     * created at the corridor wall so rooms remain connected to the corridor network.
     *
     * For STAIRS / ELEVATOR, connectedFloorId optionally links to another floor.
     */
    fun addBuildingNode(
        name: String,
        type: SemanticNodeType,
        side: CorridorSide? = null,
        roomSize: RoomSize? = null,
        connectedFloorId: String? = null,
        connectedNodeId: String? = null
    ): BuildingNode? {

        if (!_state.value.isMapping) return null
        if (name.isBlank()) return null

        // Rooms must have a side and a size.
        if (type == SemanticNodeType.ROOM) {
            if (side == null || roomSize == null) return null
        }

        val position = computeCurrentMapPosition()
        val headingAngle = activeMapDirection.angleRadians()

        val buildingNode = BuildingNode(
            name = name.trim(),
            type = type,
            x = position.x,
            z = position.z,
            side = side,
            roomSize = roomSize,
            rotationRadians = headingAngle,
            floorId = activeFloorId,
            connectedFloorId = connectedFloorId?.takeIf { it.isNotBlank() },
            connectedNodeId = connectedNodeId?.takeIf { it.isNotBlank() }
        )

        buildingNodesList.add(buildingNode)

        // Automatically attach a DOOR node at the computed corridor-wall door point
        // and a NavigationEdge so every room is connected to its corridor.
        if (type == SemanticNodeType.ROOM) {
            val roomSide = side!!
            val size = roomSize!!
            val roomGeom = computeRoomGeometry(buildingNode, IndoorMap.DEFAULT_CORRIDOR_WIDTH_METERS)
            val doorNode = BuildingNode(
                name = "${name.trim()} Door",
                type = SemanticNodeType.DOOR,
                x = roomGeom.doorPoint.x,
                z = roomGeom.doorPoint.z,
                side = roomSide,
                roomSize = null,
                rotationRadians = headingAngle,
                floorId = activeFloorId,
                connectedNodeId = buildingNode.id
            )
            buildingNodesList.add(doorNode)

            val edgeDistance = (IndoorMap.DEFAULT_CORRIDOR_WIDTH_METERS / 2f) + (size.depthMeters / 2f)
            navigationEdgesList.add(
                NavigationEdge(
                    fromNodeId = buildingNode.id,
                    toNodeId = doorNode.id,
                    distanceMeters = edgeDistance,
                    bidirectional = true,
                    accessible = true
                )
            )
        }

        // If the user explicitly marks a JUNCTION node, ensure a corridor MapNode exists here:
        // - If the user walked a valid distance, create a new corridor MapNode.
        // - If still right at the anchor node (short segment), promote that anchor node's label
        //   (without overwriting START/Entrance) so the junction attaches cleanly to the graph.
        if (type == SemanticNodeType.JUNCTION) {
            val startNode = currentSegmentStartNode
            val junctionLabel = name.trim().ifBlank { "Junction" }
            if (startNode != null && activeSegmentDistance >= config.minSegmentDistanceMeters) {
                val nextNodeId = nodesList.size
                val seg = PathSegment(
                    id = segmentsList.size,
                    startNodeId = startNode.id,
                    endNodeId = nextNodeId,
                    distanceMeters = activeSegmentDistance,
                    directionRadians = headingAngle
                )
                segmentsList.add(seg)
                completedPathDistance += activeSegmentDistance

                val junctionMapNode = MapNode(
                    id = nextNodeId,
                    x = position.x,
                    z = position.z,
                    type = NodeType.TURN,
                    label = junctionLabel
                )
                nodesList.add(junctionMapNode)
                currentSegmentStartNode = junctionMapNode
                activeSegmentDistance = 0f
                lastActionWasConnect = false
            } else if (startNode != null && startNode.type != NodeType.START) {
                val idx = nodesList.indexOfFirst { it.id == startNode.id }
                if (idx >= 0) {
                    val promoted = startNode.copy(label = junctionLabel)
                    nodesList[idx] = promoted
                    currentSegmentStartNode = promoted
                }
            }
        }

        updateState(
            isPaused = _state.value.isPaused,
            pauseMessage = _state.value.pauseMessage
        )

        return buildingNode
    }

    /**
     * Updates an existing semantic building node.
     * For ROOM nodes, automatically repositions the linked wall DOOR node and updates its edge length.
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
        val index = buildingNodesList.indexOfFirst { it.id == nodeId }
        if (index < 0) return null

        val existing = buildingNodesList[index]
        val newName = name?.trim()?.takeIf { it.isNotEmpty() } ?: existing.name
        if (newName.isBlank()) return null

        val updated = existing.copy(
            name = newName,
            side = side ?: existing.side,
            roomSize = roomSize ?: existing.roomSize,
            connectedFloorId = if (updateConnectedFloor) {
                connectedFloorId?.takeIf { it.isNotBlank() }
            } else {
                connectedFloorId?.takeIf { it.isNotBlank() } ?: existing.connectedFloorId
            },
            connectedNodeId = if (updateConnectedNode) {
                connectedNodeId?.takeIf { it.isNotBlank() }
            } else {
                connectedNodeId?.takeIf { it.isNotBlank() } ?: existing.connectedNodeId
            }
        )
        buildingNodesList[index] = updated

        // Keep auto-generated room door and Room <-> Door edge in sync
        if (updated.type == SemanticNodeType.ROOM) {
            val roomGeom = computeRoomGeometry(updated, IndoorMap.DEFAULT_CORRIDOR_WIDTH_METERS)
            val doorIndex = buildingNodesList.indexOfFirst {
                it.type == SemanticNodeType.DOOR && it.connectedNodeId == updated.id
            }
            if (doorIndex >= 0) {
                val door = buildingNodesList[doorIndex]
                val updatedDoor = door.copy(
                    name = "${updated.name} Door",
                    x = roomGeom.doorPoint.x,
                    z = roomGeom.doorPoint.z,
                    side = updated.side
                )
                buildingNodesList[doorIndex] = updatedDoor

                val depth = (updated.roomSize ?: RoomSize.MEDIUM).depthMeters
                val edgeDist = (IndoorMap.DEFAULT_CORRIDOR_WIDTH_METERS / 2f) + (depth / 2f)
                val edgeIndex = navigationEdgesList.indexOfFirst {
                    (it.fromNodeId == updated.id && it.toNodeId == updatedDoor.id) ||
                        (it.fromNodeId == updatedDoor.id && it.toNodeId == updated.id)
                }
                if (edgeIndex >= 0) {
                    navigationEdgesList[edgeIndex] = navigationEdgesList[edgeIndex].copy(
                        distanceMeters = edgeDist
                    )
                }
            }
        }

        if (_state.value.isMapping || _state.value.buildingNodes.isNotEmpty()) {
            updateState(
                isPaused = _state.value.isPaused,
                pauseMessage = _state.value.pauseMessage
            )
        }
        return updated
    }

    /**
     * Removes a semantic building node (and any auto-generated room door and edges referencing it).
     */
    fun removeBuildingNode(nodeId: String): Boolean {
        val target = buildingNodesList.firstOrNull { it.id == nodeId } ?: return false
        val idsToRemove = mutableSetOf(nodeId)
        if (target.type == SemanticNodeType.ROOM) {
            buildingNodesList
                .filter { it.type == SemanticNodeType.DOOR && it.connectedNodeId == nodeId }
                .forEach { idsToRemove.add(it.id) }
        }

        buildingNodesList.removeAll { it.id in idsToRemove }
        navigationEdgesList.removeAll {
            it.fromNodeId in idsToRemove || it.toNodeId in idsToRemove
        }

        updateState(
            isPaused = _state.value.isPaused,
            pauseMessage = _state.value.pauseMessage
        )
        return true
    }

    /**
     * Jumps the active corridor anchor back to an existing corridor node
     * (e.g., a Junction or turn node) so a new corridor branch can be walked from it.
     * Any in-progress segment from the previous branch is finalized first if non-empty.
     */
    fun branchFromNode(nodeId: Int, currentPose: Pose? = null): Boolean {
        if (!_state.value.isMapping) return false
        val targetNode = nodesList.firstOrNull { it.id == nodeId } ?: return false
        val startNode = currentSegmentStartNode ?: return false

        // Finalize current branch segment if user walked on it
        if (activeSegmentDistance >= config.minSegmentDistanceMeters) {
            val endPos = computeCurrentMapPosition()
            val endId = nodesList.size
            val segment = PathSegment(
                id = segmentsList.size,
                startNodeId = startNode.id,
                endNodeId = endId,
                distanceMeters = activeSegmentDistance,
                directionRadians = activeMapDirection.angleRadians()
            )
            segmentsList.add(segment)
            completedPathDistance += activeSegmentDistance
            nodesList.add(
                MapNode(
                    id = endId,
                    x = endPos.x,
                    z = endPos.z,
                    type = NodeType.END,
                    label = "Dead End"
                )
            )
        }

        currentSegmentStartNode = targetNode
        activeSegmentDistance = 0f
        lastActionWasConnect = false

        val pose = currentPose ?: lastPose
        if (pose != null) {
            val currentCamHeading = pose.horizontalForward()
            activeWorldDirection = currentCamHeading
            val rightComponent = -currentCamHeading.x * initialWorldHeading.z + currentCamHeading.z * initialWorldHeading.x
            val forwardComponent = currentCamHeading.x * initialWorldHeading.x + currentCamHeading.z * initialWorldHeading.z
            activeMapDirection = Vector2D(rightComponent, forwardComponent).normalized()
            lastPose = pose
        }

        updateState(
            isPaused = _state.value.isPaused,
            pauseMessage = _state.value.pauseMessage
        )
        return true
    }

    /**
     * Connects the current corridor anchor to an existing corridor [MapNode] to close a loop
     * or create a T-junction joining an existing corridor.
     */
    fun connectToNode(targetNodeId: Int, currentPose: Pose? = null): Boolean {
        if (!_state.value.isMapping) return false
        val startNode = currentSegmentStartNode ?: return false
        val targetNode = nodesList.firstOrNull { it.id == targetNodeId } ?: return false
        if (targetNode.id == startNode.id) return false

        val alreadyConnected = segmentsList.any {
            (it.startNodeId == startNode.id && it.endNodeId == targetNode.id) ||
                (it.startNodeId == targetNode.id && it.endNodeId == startNode.id)
        }
        if (alreadyConnected) return false

        val displacement = Vector2D(targetNode.x - startNode.x, targetNode.z - startNode.z)
        val segDistance = if (activeSegmentDistance >= config.minSegmentDistanceMeters) {
            activeSegmentDistance
        } else {
            displacement.length
        }
        val dirRadians = if (displacement.length > 1e-4f) {
            displacement.normalized().angleRadians()
        } else {
            activeMapDirection.angleRadians()
        }

        segmentsList.add(
            PathSegment(
                id = segmentsList.size,
                startNodeId = startNode.id,
                endNodeId = targetNode.id,
                distanceMeters = segDistance,
                directionRadians = dirRadians
            )
        )
        completedPathDistance += segDistance

        currentSegmentStartNode = targetNode
        activeSegmentDistance = 0f
        lastActionWasConnect = true

        val pose = currentPose ?: lastPose
        if (pose != null) {
            val currentCamHeading = pose.horizontalForward()
            activeWorldDirection = currentCamHeading
            val rightComponent = -currentCamHeading.x * initialWorldHeading.z + currentCamHeading.z * initialWorldHeading.x
            val forwardComponent = currentCamHeading.x * initialWorldHeading.x + currentCamHeading.z * initialWorldHeading.z
            activeMapDirection = Vector2D(rightComponent, forwardComponent).normalized()
            lastPose = pose
        }

        updateState(
            isPaused = _state.value.isPaused,
            pauseMessage = _state.value.pauseMessage
        )
        return true
    }

    /**
     * Called when the user presses FINISH.
     * Stops tracking, finalizes the last segment (unless a loop was just closed with no further walking),
     * generates unified navigation edges, and returns the completed IndoorMap.
     */
    fun finishMapping(finalPose: Pose?, mapName: String = "Indoor Map"): IndoorMap? {
        if (!_state.value.isMapping) return null
        val startNode = currentSegmentStartNode ?: return null

        val currentMapPos = computeCurrentMapPosition()
        val skipTrailingEnd = lastActionWasConnect && activeSegmentDistance < config.minSegmentDistanceMeters

        if (!skipTrailingEnd) {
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
        }

        val unifiedEdges = buildUnifiedNavigationEdges(
            nodes = nodesList,
            segments = segmentsList,
            buildingNodes = buildingNodesList,
            existingEdges = navigationEdgesList
        )
        navigationEdgesList.clear()
        navigationEdgesList.addAll(unifiedEdges)

        val directDist = currentMapPos.length
        val totalDist = completedPathDistance

        val indoorMap = IndoorMap(
            name = mapName.ifBlank { "Indoor Map" },
            nodes = nodesList.toList(),
            segments = segmentsList.toList(),
            totalDistanceMeters = totalDist,
            directDistanceMeters = directDist,
            buildingId = activeBuildingId,
            floorId = activeFloorId,
            floorLabel = activeFloorLabel,
            floorNumber = activeFloorNumber,
            buildingNodes = buildingNodesList.toList(),
            navigationEdges = navigationEdgesList.toList()
        )

        lastActionWasConnect = false
        _state.value = _state.value.copy(
            isMapping = false,
            currentSegmentDistance = 0f,
            totalPathDistance = totalDist,
            directDistance = directDist,
            currentPosition = currentMapPos,
            buildingId = activeBuildingId,
            floorId = activeFloorId,
            floorLabel = activeFloorLabel,
            floorNumber = activeFloorNumber,
            currentAnchorNodeId = null,
            nodes = nodesList.toList(),
            segments = segmentsList.toList(),
            buildingNodes = buildingNodesList.toList(),
            navigationEdges = navigationEdgesList.toList(),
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
        buildingNodesList.clear()
        navigationEdgesList.clear()
        currentSegmentStartNode = null
        wasPaused = false
        lastActionWasConnect = false
        _state.value = MappingEngineState(
            buildingId = activeBuildingId,
            floorId = activeFloorId,
            floorLabel = activeFloorLabel,
            floorNumber = activeFloorNumber
        )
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

        _state.value = MappingEngineState(
            isMapping = isMapping,
            isPaused = isPaused,
            pauseMessage = pauseMessage,
            currentSegmentDistance = activeSegmentDistance,
            totalPathDistance = totalDist,
            directDistance = directDist,
            currentPosition = currentPos,
            currentHeading = activeMapDirection,
            buildingId = activeBuildingId,
            floorId = activeFloorId,
            floorLabel = activeFloorLabel,
            floorNumber = activeFloorNumber,
            currentAnchorNodeId = currentSegmentStartNode?.id,
            nodes = nodesList.toList(),
            segments = segmentsList.toList(),
            buildingNodes = buildingNodesList.toList(),
            navigationEdges = navigationEdgesList.toList(),
            completedMap = _state.value.completedMap
        )
    }
}
