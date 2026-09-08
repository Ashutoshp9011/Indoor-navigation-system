package com.indoornav.mapping

import com.indoornav.data.IndoorMap
import com.indoornav.data.NodeType
import com.indoornav.data.Pose
import com.indoornav.data.TrackingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
}
