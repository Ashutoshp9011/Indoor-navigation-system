package com.indoornav.mapping

import com.indoornav.data.BuildingNode
import com.indoornav.data.CorridorSide
import com.indoornav.data.IndoorMap
import com.indoornav.data.NodeType
import com.indoornav.data.Pose
import com.indoornav.data.RoomSize
import com.indoornav.data.SemanticNodeType
import com.indoornav.data.TrackingConfig
import com.indoornav.data.buildUnifiedNavigationEdges
import com.indoornav.data.computeRoomGeometry
import com.indoornav.data.corridorNodeKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class IndoorMapEngineTest {

    private lateinit var engine: IndoorMapEngine
    private val config = TrackingConfig(
        positionNoiseThresholdMeters = 0.01f,
        minSegmentDistanceMeters = 0.1f,
        maxSingleFrameJumpMeters = 2.0f
    )

    @Before
    fun setup() {
        engine = IndoorMapEngine(config)
    }

    /**
     * Helper to create a Pose with a specific (x, y, z) and horizontal heading angle in radians.
     * Angle 0 = facing forward along -Z in ARCore coordinates (vx = 0, vz = -1).
     */
    private fun createPose(
        x: Float,
        y: Float,
        z: Float,
        headingAngleRad: Float = 0f
    ): Pose {
        // Quaternion rotation around Y axis by headingAngleRad:
        // qy = sin(theta / 2), qw = cos(theta / 2)
        val halfAngle = headingAngleRad / 2f
        return Pose(
            x = x,
            y = y,
            z = z,
            yaw = headingAngleRad,
            qx = 0f,
            qy = sin(halfAngle),
            qz = 0f,
            qw = cos(halfAngle)
        )
    }

    @Test
    fun testStartMappingInitializesOriginAndNode0() {
        val initialPose = createPose(x = 5f, y = 1.2f, z = 10f)
        engine.startMapping(initialPose)

        val state = engine.state.value
        assertTrue(state.isMapping)
        assertFalse(state.isPaused)
        assertEquals(0f, state.currentSegmentDistance, 0.001f)
        assertEquals(0f, state.totalPathDistance, 0.001f)
        assertEquals(0f, state.directDistance, 0.001f)
        assertEquals(0f, state.currentPosition.x, 0.001f)
        assertEquals(0f, state.currentPosition.z, 0.001f)

        assertEquals(1, state.nodes.size)
        val node0 = state.nodes[0]
        assertEquals(0, node0.id)
        assertEquals(0f, node0.x, 0.001f)
        assertEquals(0f, node0.z, 0.001f)
        assertEquals(NodeType.START, node0.type)
        assertEquals("Entrance", node0.label)
    }

    @Test
    fun testStraightForwardWalkingDistanceAccumulation() {
        // Initial forward points along -Z (ARCore standard forward)
        val startPose = createPose(x = 0f, y = 1.4f, z = 0f)
        engine.startMapping(startPose)

        // Walk forward 12 meters along -Z in steps of 1m
        for (i in 1..12) {
            val stepPose = createPose(x = 0f, y = 1.4f, z = -i.toFloat())
            engine.onPoseUpdate(stepPose)
        }

        val state = engine.state.value
        assertEquals(12f, state.currentSegmentDistance, 0.05f)
        assertEquals(12f, state.totalPathDistance, 0.05f)
        assertEquals(12f, state.directDistance, 0.05f)
        // In 2D map coordinates, forward is along +Z
        assertEquals(0f, state.currentPosition.x, 0.05f)
        assertEquals(12f, state.currentPosition.z, 0.05f)
    }

    @Test
    fun testVerticalMotionIgnored() {
        val startPose = createPose(x = 0f, y = 1.4f, z = 0f)
        engine.startMapping(startPose)

        // Move phone up and down without any horizontal translation
        val upPose = createPose(x = 0f, y = 1.9f, z = 0f)
        engine.onPoseUpdate(upPose)

        val downPose = createPose(x = 0f, y = 0.8f, z = 0f)
        engine.onPoseUpdate(downPose)

        val state = engine.state.value
        assertEquals("Vertical motion must not add distance", 0f, state.currentSegmentDistance, 0.001f)
        assertEquals(0f, state.totalPathDistance, 0.001f)
    }

    @Test
    fun testSidewaysMotionIgnored() {
        val startPose = createPose(x = 0f, y = 1.4f, z = 0f)
        engine.startMapping(startPose)

        // Move phone sideways (along X axis, perpendicular to active forward Z axis)
        val leftPose = createPose(x = 1.5f, y = 1.4f, z = 0f)
        engine.onPoseUpdate(leftPose)

        val rightPose = createPose(x = -1.5f, y = 1.4f, z = 0f)
        engine.onPoseUpdate(rightPose)

        val state = engine.state.value
        assertEquals("Sideways motion perpendicular to heading must not add distance", 0f, state.currentSegmentDistance, 0.001f)
    }

    @Test
    fun testRotationInPlaceIgnored() {
        val startPose = createPose(x = 0f, y = 1.4f, z = 0f, headingAngleRad = 0f)
        engine.startMapping(startPose)

        // Rotate phone without changing position (x, y, z remain 0)
        val rotatedPose1 = createPose(x = 0f, y = 1.4f, z = 0f, headingAngleRad = (PI / 4).toFloat())
        engine.onPoseUpdate(rotatedPose1)

        val rotatedPose2 = createPose(x = 0f, y = 1.4f, z = 0f, headingAngleRad = (PI / 2).toFloat())
        engine.onPoseUpdate(rotatedPose2)

        val state = engine.state.value
        assertEquals("Rotating phone in place must not add distance", 0f, state.currentSegmentDistance, 0.001f)
    }

    @Test
    fun testNoiseThresholdFiltersMicroJitter() {
        val startPose = createPose(x = 0f, y = 1.4f, z = 0f)
        engine.startMapping(startPose)

        // Move by 0.005m forward (less than config.positionNoiseThresholdMeters of 0.01m)
        val jitterPose = createPose(x = 0f, y = 1.4f, z = -0.005f)
        engine.onPoseUpdate(jitterPose)

        val state = engine.state.value
        assertEquals("Micro-jitter below threshold must be ignored", 0f, state.currentSegmentDistance, 0.001f)
    }

    @Test
    fun testPauseAndResumePreventsSuddenJump() {
        val startPose = createPose(x = 0f, y = 1.4f, z = 0f)
        engine.startMapping(startPose)

        // Walk 2 meters
        val walkPose = createPose(x = 0f, y = 1.4f, z = -2.0f)
        engine.onPoseUpdate(walkPose)
        assertEquals(2.0f, engine.state.value.currentSegmentDistance, 0.05f)

        // Tracking paused
        engine.onTrackingPaused("Tracking paused. Move phone slowly.")
        assertTrue(engine.state.value.isPaused)

        // Tracking resumes at a new position 5 meters away
        val resumedPose = createPose(x = 0f, y = 1.4f, z = -7.0f)
        engine.onPoseUpdate(resumedPose)

        // Distance should NOT have jumped by 5 meters; it should remain 2.0 meters
        assertEquals("Resuming from pause must not introduce a sudden distance jump", 2.0f, engine.state.value.currentSegmentDistance, 0.05f)
    }

    @Test
    fun testExampleUserJourneyWithTurns() {
        // Journey specified in Prompt Section 6:
        // 1. Entrance (0, 0)
        // 2. Walk straight 12 meters
        // 3. RIGHT turn
        // 4. Walk 8 meters
        // 5. LEFT turn
        // 6. Walk 5 meters
        // 7. FINISH

        // Step 1: START (facing forward along -Z)
        var currentZ = 0f
        var currentX = 0f
        val startPose = createPose(x = currentX, y = 1.4f, z = currentZ, headingAngleRad = 0f)
        engine.startMapping(startPose)

        // Step 2: Walk straight 12 meters (in 1m steps)
        for (i in 1..12) {
            currentZ = -i.toFloat()
            val pose = createPose(x = currentX, y = 1.4f, z = currentZ, headingAngleRad = 0f)
            engine.onPoseUpdate(pose)
        }
        assertEquals(12f, engine.state.value.currentSegmentDistance, 0.05f)

        // Step 3: RIGHT turn (facing East along +X, headingAngleRad = -PI/2)
        val turnRightPose = createPose(x = currentX, y = 1.4f, z = currentZ, headingAngleRad = (-PI / 2).toFloat())
        engine.onTurn(NodeType.TURN_RIGHT, turnRightPose)

        // Verify segment 0 finalized, distance reset to 0
        assertEquals(1, engine.state.value.segments.size)
        assertEquals(12f, engine.state.value.segments[0].distanceMeters, 0.05f)
        assertEquals(0f, engine.state.value.currentSegmentDistance, 0.001f)
        assertEquals(2, engine.state.value.nodes.size)
        assertEquals(NodeType.TURN_RIGHT, engine.state.value.nodes[1].type)

        // Step 4: Walk 8 meters in the new direction (along +X in 1m steps)
        for (i in 1..8) {
            currentX = i.toFloat()
            val pose = createPose(x = currentX, y = 1.4f, z = currentZ, headingAngleRad = (-PI / 2).toFloat())
            engine.onPoseUpdate(pose)
        }
        assertEquals(8f, engine.state.value.currentSegmentDistance, 0.05f)
        assertEquals(20f, engine.state.value.totalPathDistance, 0.05f)

        // Step 5: LEFT turn back to original forward heading (headingAngleRad = 0)
        val turnLeftPose = createPose(x = currentX, y = 1.4f, z = currentZ, headingAngleRad = 0f)
        engine.onTurn(NodeType.TURN_LEFT, turnLeftPose)

        assertEquals(2, engine.state.value.segments.size)
        assertEquals(8f, engine.state.value.segments[1].distanceMeters, 0.05f)
        assertEquals(0f, engine.state.value.currentSegmentDistance, 0.001f)
        assertEquals(3, engine.state.value.nodes.size)
        assertEquals(NodeType.TURN_LEFT, engine.state.value.nodes[2].type)

        // Step 6: Walk 5 meters forward (along -Z again, in 1m steps)
        for (i in 1..5) {
            currentZ = -12f - i.toFloat()
            val pose = createPose(x = currentX, y = 1.4f, z = currentZ, headingAngleRad = 0f)
            engine.onPoseUpdate(pose)
        }
        assertEquals(5f, engine.state.value.currentSegmentDistance, 0.05f)
        assertEquals(25f, engine.state.value.totalPathDistance, 0.05f)

        // Step 7: FINISH
        val finalPose = createPose(x = currentX, y = 1.4f, z = currentZ, headingAngleRad = 0f)
        val finalMap = engine.finishMapping(finalPose, "Office Floor 1")
        assertNotNull(finalMap)
        assertEquals("Office Floor 1", finalMap!!.name)
        assertEquals("Total path length must be 12 + 8 + 5 = 25m", 25f, finalMap.totalDistanceMeters, 0.1f)
        assertEquals(4, finalMap.nodes.size)
        assertEquals(3, finalMap.segments.size)

        // Direct distance from (0, 0) to (8, 17) = sqrt(8^2 + 17^2) = sqrt(64 + 289) = sqrt(353) approx 18.79m
        val expectedDirect = sqrt(8f * 8f + 17f * 17f)
        assertEquals(expectedDirect, finalMap.directDistanceMeters, 0.2f)

        // Check node types
        assertEquals(NodeType.START, finalMap.nodes[0].type)
        assertEquals(NodeType.TURN_RIGHT, finalMap.nodes[1].type)
        assertEquals(NodeType.TURN_LEFT, finalMap.nodes[2].type)
        assertEquals(NodeType.END, finalMap.nodes[3].type)

        // Check segment distances
        assertEquals(12f, finalMap.segments[0].distanceMeters, 0.1f)
        assertEquals(8f, finalMap.segments[1].distanceMeters, 0.1f)
        assertEquals(5f, finalMap.segments[2].distanceMeters, 0.1f)
    }

    @Test
    fun testIndoorMapJsonSerializationRoundTrip() {
        val startPose = createPose(0f, 1.4f, 0f)
        engine.startMapping(startPose)

        for (i in 1..10) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        engine.onTurn(NodeType.TURN_RIGHT, createPose(0f, 1.4f, -10f, (-PI / 2).toFloat()))
        for (i in 1..5) {
            engine.onPoseUpdate(createPose(i.toFloat(), 1.4f, -10f, (-PI / 2).toFloat()))
        }

        val originalMap = engine.finishMapping(createPose(5f, 1.4f, -10f), "Lab Corridor")!!

        val json = originalMap.toJson()
        val deserialized = IndoorMap.fromJson(json)

        assertEquals(originalMap.id, deserialized.id)
        assertEquals(originalMap.name, deserialized.name)
        assertEquals(originalMap.totalDistanceMeters, deserialized.totalDistanceMeters, 0.001f)
        assertEquals(originalMap.directDistanceMeters, deserialized.directDistanceMeters, 0.001f)
        assertEquals(originalMap.nodes.size, deserialized.nodes.size)
        assertEquals(originalMap.segments.size, deserialized.segments.size)

        for (i in originalMap.nodes.indices) {
            assertEquals(originalMap.nodes[i].id, deserialized.nodes[i].id)
            assertEquals(originalMap.nodes[i].x, deserialized.nodes[i].x, 0.001f)
            assertEquals(originalMap.nodes[i].z, deserialized.nodes[i].z, 0.001f)
            assertEquals(originalMap.nodes[i].type, deserialized.nodes[i].type)
            assertEquals(originalMap.nodes[i].label, deserialized.nodes[i].label)
        }
    }

    @Test
    fun testRoomAutoCreatesDoorAndEdgeAndPersistsOnFinish() {
        engine.setFloorInfo(
            buildingId = "eng-block",
            floorId = "floor-2",
            floorLabel = "Floor 2",
            floorNumber = 2
        )
        engine.startMapping(createPose(0f, 1.4f, 0f))
        for (i in 1..4) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }

        val room = engine.addBuildingNode(
            name = "Lab 201",
            type = SemanticNodeType.ROOM,
            side = CorridorSide.RIGHT,
            roomSize = RoomSize.LARGE
        )
        assertNotNull(room)

        val stairs = engine.addBuildingNode(
            name = "East Stairs",
            type = SemanticNodeType.STAIRS,
            connectedFloorId = "floor-3"
        )
        assertNotNull(stairs)

        val elevator = engine.addBuildingNode(
            name = "Lift A",
            type = SemanticNodeType.ELEVATOR,
            connectedFloorId = "floor-1"
        )
        assertNotNull(elevator)

        val map = engine.finishMapping(createPose(0f, 1.4f, -4f), "Engineering F2")!!
        assertEquals("eng-block", map.buildingId)
        assertEquals("floor-2", map.floorId)
        assertEquals("Floor 2", map.floorLabel)
        assertEquals(2, map.floorNumber)

        // Room + auto-generated Door + Stairs + Elevator = 4 building nodes
        assertEquals(4, map.buildingNodes.size)
        val door = map.buildingNodes.firstOrNull { it.type == SemanticNodeType.DOOR }
        assertNotNull("Room must automatically create a connecting door", door)
        assertEquals(room!!.id, door!!.connectedNodeId)

        // Door stores computed wall doorPoint (corridor width = 2.4m => +1.2m on RIGHT side)
        val expectedGeom = computeRoomGeometry(room)
        assertEquals(expectedGeom.doorPoint.x, door.x, 0.001f)
        assertEquals(expectedGeom.doorPoint.z, door.z, 0.001f)

        // Unified navigation edges: room<->door, corridor-0<->corridor-1, door<->corridor, stairs<->corridor, elevator<->corridor
        assertTrue(map.navigationEdges.any {
            (it.fromNodeId == room.id && it.toNodeId == door.id) ||
                (it.fromNodeId == door.id && it.toNodeId == room.id)
        })
        assertTrue(map.navigationEdges.any {
            (it.fromNodeId == corridorNodeKey(0) && it.toNodeId == corridorNodeKey(1)) ||
                (it.fromNodeId == corridorNodeKey(1) && it.toNodeId == corridorNodeKey(0))
        })
        assertTrue(map.navigationEdges.any { it.fromNodeId == door.id && it.toNodeId.startsWith("corridor-") })
        assertTrue(map.navigationEdges.any { it.fromNodeId == stairs!!.id && !it.accessible })
        assertTrue(map.navigationEdges.any { it.fromNodeId == elevator!!.id && it.accessible })
        val expectedEdgeCount = map.navigationEdges.size
        assertEquals(5, expectedEdgeCount)

        // JSON round-trip preserves all new fields
        val roundTripped = IndoorMap.fromJson(map.toJson())
        assertEquals("eng-block", roundTripped.buildingId)
        assertEquals("floor-2", roundTripped.floorId)
        assertEquals("Floor 2", roundTripped.floorLabel)
        assertEquals(2, roundTripped.floorNumber)
        assertEquals(4, roundTripped.buildingNodes.size)
        assertEquals(expectedEdgeCount, roundTripped.navigationEdges.size)
        assertEquals(
            "floor-3",
            roundTripped.buildingNodes.first { it.type == SemanticNodeType.STAIRS }.connectedFloorId
        )
        assertEquals(
            "floor-1",
            roundTripped.buildingNodes.first { it.type == SemanticNodeType.ELEVATOR }.connectedFloorId
        )
    }

    @Test
    fun testRoomGeometryLeftVsRightPlacement() {
        val rightRoom = BuildingNode(
            name = "R101",
            type = SemanticNodeType.ROOM,
            x = 0f,
            z = 5f,
            side = CorridorSide.RIGHT,
            roomSize = RoomSize.MEDIUM,
            rotationRadians = 0f // facing +Z
        )
        val leftRoom = rightRoom.copy(name = "L102", side = CorridorSide.LEFT)

        val corridorWidth = 2.4f
        val rightGeom = computeRoomGeometry(rightRoom, corridorWidth)
        val leftGeom = computeRoomGeometry(leftRoom, corridorWidth)

        // Right room door sits at +1.2m on X; center sits at +1.2 + 2.0 = +3.2m
        assertEquals(1.2f, rightGeom.doorPoint.x, 0.001f)
        assertEquals(5f, rightGeom.doorPoint.z, 0.001f)
        assertEquals(3.2f, rightGeom.center.x, 0.001f)

        // Left room door sits at -1.2m on X; center sits at -3.2m
        assertEquals(-1.2f, leftGeom.doorPoint.x, 0.001f)
        assertEquals(5f, leftGeom.doorPoint.z, 0.001f)
        assertEquals(-3.2f, leftGeom.center.x, 0.001f)
    }

    @Test
    fun testJunctionBranchingAndDeadEndDetection() {
        engine.startMapping(createPose(0f, 1.4f, 0f))

        // Walk 5m forward to junction
        for (i in 1..5) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        val junctionNode = engine.addBuildingNode("Main Junction", SemanticNodeType.JUNCTION)
        assertNotNull(junctionNode)
        // Junction should create corridor Node 1
        val junctionMapNodeId = engine.state.value.nodes.last().id
        assertEquals(1, junctionMapNodeId)

        // Branch 1: continue straight 4m
        for (i in 6..9) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }

        // Branch back to junction node #1, marking previous end as Dead End
        assertTrue(engine.branchFromNode(junctionMapNodeId, createPose(0f, 1.4f, -5f, (-PI / 2).toFloat())))

        // Branch 2: walk right 4m (+X)
        for (i in 1..4) {
            engine.onPoseUpdate(createPose(i.toFloat(), 1.4f, -5f, (-PI / 2).toFloat()))
        }

        val map = engine.finishMapping(createPose(4f, 1.4f, -5f, (-PI / 2).toFloat()), "T-Junction Floor")!!
        val topology = map.analyzeTopology()

        // Node 1 connects to Node 0 (Entrance), Node 2 (Dead End), and Node 3 (Exit) => degree 3 junction!
        assertTrue("Node 1 should be detected as a 3-branch junction", junctionMapNodeId in topology.junctionNodeIds)
        assertEquals(3, topology.nodeDegrees[junctionMapNodeId])

        // All 3 branch endpoints have degree 1 (dead ends / terminals)
        assertEquals(3, topology.deadEndNodeIds.size)
        assertTrue(0 in topology.deadEndNodeIds)
        assertTrue(2 in topology.deadEndNodeIds)
        assertTrue(3 in topology.deadEndNodeIds)
    }

    @Test
    fun testResetClearsBuildingNodesAndEdges() {
        engine.startMapping(createPose(0f, 1.4f, 0f))
        engine.addBuildingNode("Room 1", SemanticNodeType.ROOM, CorridorSide.LEFT, RoomSize.SMALL)
        assertEquals(2, engine.state.value.buildingNodes.size) // room + door

        engine.reset()
        assertTrue(engine.state.value.buildingNodes.isEmpty())
        assertTrue(engine.state.value.navigationEdges.isEmpty())
        assertTrue(engine.state.value.nodes.isEmpty())
        assertTrue(engine.state.value.segments.isEmpty())
    }

    @Test
    fun testLegacyJsonWithoutOptionalFieldsLoadsSafely() {
        val legacyJson = JSONObject(
            """
            {
              "id": "legacy-1",
              "name": "Old Map",
              "createdAt": 1700000000000,
              "totalDistanceMeters": 10.0,
              "directDistanceMeters": 10.0,
              "nodes": [
                {"id": 0, "x": 0.0, "z": 0.0, "type": "START", "label": "Entrance"},
                {"id": 1, "x": 0.0, "z": 10.0, "type": "END", "label": "Exit"}
              ],
              "segments": [
                {"id": 0, "startNodeId": 0, "endNodeId": 1, "distanceMeters": 10.0, "directionRadians": 0.0}
              ]
            }
            """.trimIndent()
        )
        val parsed = IndoorMap.fromJson(legacyJson)
        assertEquals("legacy-1", parsed.id)
        assertEquals(IndoorMap.DEFAULT_BUILDING_ID, parsed.buildingId)
        assertEquals(IndoorMap.DEFAULT_FLOOR_ID, parsed.floorId)
        assertEquals(IndoorMap.DEFAULT_FLOOR_LABEL, parsed.floorLabel)
        assertEquals(IndoorMap.DEFAULT_FLOOR_NUMBER, parsed.floorNumber)
        assertTrue(parsed.buildingNodes.isEmpty())
        assertTrue(parsed.navigationEdges.isEmpty())
        assertNull(parsed.buildingNodes.firstOrNull())
    }

    @Test
    fun testShortSegmentJunctionPromotesAnchorNodeLabel() {
        engine.startMapping(createPose(0f, 1.4f, 0f))
        for (i in 1..4) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        // Turn right creates Node 1 with activeSegmentDistance == 0f
        engine.onTurn(NodeType.TURN_RIGHT, createPose(0f, 1.4f, -4f, (-PI / 2).toFloat()))
        assertEquals(2, engine.state.value.nodes.size)

        // Mark junction immediately on the turn node (short segment < minSegmentDistanceMeters)
        val junction = engine.addBuildingNode("Atrium Junction", SemanticNodeType.JUNCTION)
        assertNotNull(junction)
        // Should promote Node 1's label rather than creating a duplicate 0m node
        assertEquals(2, engine.state.value.nodes.size)
        assertEquals("Atrium Junction", engine.state.value.nodes[1].label)
    }

    @Test
    fun testConnectToNodeClosesCorridorLoopWithoutDuplicateEnd() {
        engine.startMapping(createPose(0f, 1.4f, 0f))
        // Walk 5m forward to Node 1
        for (i in 1..5) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        engine.onTurn(NodeType.TURN_RIGHT, createPose(0f, 1.4f, -5f, (-PI / 2).toFloat()))

        // Walk 5m right to Node 2
        for (i in 1..5) {
            engine.onPoseUpdate(createPose(i.toFloat(), 1.4f, -5f, (-PI / 2).toFloat()))
        }
        engine.onTurn(NodeType.TURN_RIGHT, createPose(5f, 1.4f, -5f, (-PI).toFloat()))

        // Connect back to Entrance (Node 0) to close a triangular loop
        assertTrue(engine.connectToNode(0, createPose(0f, 1.4f, 0f)))
        // Duplicate connection should be rejected
        assertFalse(engine.connectToNode(2, createPose(0f, 1.4f, 0f)))

        val map = engine.finishMapping(createPose(0f, 1.4f, 0f), "Loop Corridor")!!
        // Should stay exactly 3 nodes & 3 segments (no redundant trailing 0m END node)
        assertEquals(3, map.nodes.size)
        assertEquals(3, map.segments.size)
        val topology = map.analyzeTopology()
        assertTrue("Closed loop should have zero dead ends", topology.deadEndNodeIds.isEmpty())
    }

    @Test
    fun testUpdateAndRemoveBuildingNodeSyncsDoorAndEdges() {
        engine.startMapping(createPose(0f, 1.4f, 0f))
        for (i in 1..3) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }

        val room = engine.addBuildingNode(
            name = "Room A",
            type = SemanticNodeType.ROOM,
            side = CorridorSide.RIGHT,
            roomSize = RoomSize.SMALL
        )!!
        assertEquals(2, engine.state.value.buildingNodes.size)
        assertEquals(1, engine.state.value.navigationEdges.size)

        // Update room name, flip side to LEFT, resize to LARGE
        val updated = engine.updateBuildingNode(
            nodeId = room.id,
            name = "Room A-Renamed",
            side = CorridorSide.LEFT,
            roomSize = RoomSize.LARGE
        )!!
        assertEquals("Room A-Renamed", updated.name)
        assertEquals(CorridorSide.LEFT, updated.side)
        assertEquals(RoomSize.LARGE, updated.roomSize)

        val updatedDoor = engine.state.value.buildingNodes.first { it.type == SemanticNodeType.DOOR }
        assertEquals("Room A-Renamed Door", updatedDoor.name)
        assertEquals(CorridorSide.LEFT, updatedDoor.side)
        assertEquals(-1.2f, updatedDoor.x, 0.001f)
        // Edge distance = corridorWidth/2 (1.2) + LARGE depth/2 (2.0) = 3.2m
        assertEquals(3.2f, engine.state.value.navigationEdges[0].distanceMeters, 0.001f)

        // Remove room: auto door and edge should also be removed
        assertTrue(engine.removeBuildingNode(room.id))
        assertTrue(engine.state.value.buildingNodes.isEmpty())
        assertTrue(engine.state.value.navigationEdges.isEmpty())
    }

    @Test
    fun testCrossFloorStairsCreatesEdgeWhenConnectedNodeIdSet() {
        engine.startMapping(createPose(0f, 1.4f, 0f))
        for (i in 1..2) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        val stairs = engine.addBuildingNode(
            name = "West Stairs",
            type = SemanticNodeType.STAIRS,
            connectedFloorId = "floor-2",
            connectedNodeId = "stairs-f2-id"
        )!!
        val map = engine.finishMapping(createPose(0f, 1.4f, -2f), "Cross Floor")!!
        assertTrue(map.navigationEdges.any {
            it.fromNodeId == stairs.id && it.toNodeId == "stairs-f2-id" && !it.accessible
        })
    }

    @Test
    fun testSummaryCountsExcludesStartAndExitFromDeadEnds() {
        // Simple straight corridor: START -> END
        engine.startMapping(createPose(0f, 1.4f, 0f))
        for (i in 1..4) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        val straight = engine.finishMapping(createPose(0f, 1.4f, -4f), "Straight")!!
        val straightCounts = straight.summaryCounts()
        assertEquals(1, straightCounts.corridors)
        assertEquals(0, straightCounts.junctions)
        assertEquals("Entrance and regular Exit should not count as dead ends", 0, straightCounts.deadEnds)

        // Branched corridor with explicit junction, abandoned "Dead End" wing, room, door, and elevator
        engine.startMapping(createPose(0f, 1.4f, 0f))
        for (i in 1..3) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        engine.addBuildingNode("Central Junction", SemanticNodeType.JUNCTION)
        val junctionId = engine.state.value.nodes.last().id
        engine.addBuildingNode("Office 1", SemanticNodeType.ROOM, CorridorSide.LEFT, RoomSize.SMALL)
        engine.addBuildingNode("Lift", SemanticNodeType.ELEVATOR, connectedFloorId = "floor-2")

        // Walk past junction, then branch back so end is labeled "Dead End"
        for (i in 4..6) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        assertTrue(engine.branchFromNode(junctionId, createPose(0f, 1.4f, -3f, (-PI / 2).toFloat())))
        for (i in 1..3) {
            engine.onPoseUpdate(createPose(i.toFloat(), 1.4f, -3f, (-PI / 2).toFloat()))
        }
        val branched = engine.finishMapping(createPose(3f, 1.4f, -3f, (-PI / 2).toFloat()), "Branched")!!
        val branchedCounts = branched.summaryCounts()
        assertEquals(3, branchedCounts.corridors)
        assertEquals(1, branchedCounts.rooms)
        assertEquals(1, branchedCounts.doors)
        assertEquals(1, branchedCounts.junctions)
        assertEquals(1, branchedCounts.verticalConnectors)
        assertEquals(1, branchedCounts.deadEnds)
    }

    @Test
    fun testClearVerticalConnectorLinkViaUpdateBuildingNode() {
        engine.startMapping(createPose(0f, 1.4f, 0f))
        val lift = engine.addBuildingNode(
            name = "Elevator 1",
            type = SemanticNodeType.ELEVATOR,
            connectedFloorId = "floor-2",
            connectedNodeId = "lift-f2"
        )!!
        val cleared = engine.updateBuildingNode(
            nodeId = lift.id,
            connectedFloorId = null,
            connectedNodeId = null,
            updateConnectedFloor = true,
            updateConnectedNode = true
        )!!
        assertNull(cleared.connectedFloorId)
        assertNull(cleared.connectedNodeId)
    }

    @Test
    fun testUnifiedEdgesDeduplicateRepeatedCallsAndLinkStandaloneDoor() {
        engine.startMapping(createPose(0f, 1.4f, 0f))
        for (i in 1..4) {
            engine.onPoseUpdate(createPose(0f, 1.4f, -i.toFloat()))
        }
        val room = engine.addBuildingNode("Room X", SemanticNodeType.ROOM, CorridorSide.RIGHT, RoomSize.MEDIUM)!!
        val manualDoor = engine.addBuildingNode(
            name = "Side Door",
            type = SemanticNodeType.DOOR,
            side = CorridorSide.RIGHT,
            connectedNodeId = room.id
        )!!
        val map = engine.finishMapping(createPose(0f, 1.4f, -4f), "Dedup Test")!!

        val rebuilt = buildUnifiedNavigationEdges(
            nodes = map.nodes,
            segments = map.segments,
            buildingNodes = map.buildingNodes,
            existingEdges = map.navigationEdges + map.navigationEdges
        )
        assertEquals("Rebuilding with duplicate edges must not increase edge count", map.navigationEdges.size, rebuilt.size)
        assertTrue(rebuilt.any {
            (it.fromNodeId == manualDoor.id && it.toNodeId == room.id) ||
                (it.fromNodeId == room.id && it.toNodeId == manualDoor.id)
        })
        assertTrue(rebuilt.any {
            it.fromNodeId == manualDoor.id && it.toNodeId.startsWith("corridor-")
        })
    }
}
