package com.indoornav.data.repository

import com.indoornav.data.BuildingNode
import com.indoornav.data.IndoorMap
import com.indoornav.data.MapNode
import com.indoornav.data.NodeType
import com.indoornav.data.PathSegment
import com.indoornav.data.SemanticNodeType
import com.indoornav.data.buildUnifiedNavigationEdges
import com.indoornav.data.clearReverseConnectorLink
import com.indoornav.data.findConflictingFloorMap
import com.indoornav.data.resolveFloorLabel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

class MapRepositoryTest {

    private lateinit var tempDir: File
    private lateinit var repository: MapRepository

    @Before
    fun setup() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "test_maps_${UUID.randomUUID()}")
        tempDir.mkdirs()
        repository = MapRepository(baseDir = tempDir)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun testSaveAndRetrieveMap() {
        val map = createSampleMap("Ground Floor", 25.4f)
        val saved = repository.saveMap(map)
        assertTrue(saved)

        val retrieved = repository.getMapById(map.id)
        assertNotNull(retrieved)
        assertEquals(map.id, retrieved!!.id)
        assertEquals("Ground Floor", retrieved.name)
        assertEquals(25.4f, retrieved.totalDistanceMeters, 0.01f)
        assertEquals(3, retrieved.nodes.size)
        assertEquals(2, retrieved.segments.size)
    }

    @Test
    fun testGetAllMapsSortedByDate() {
        val map1 = createSampleMap("Map A", 10f, createdAt = 1000L)
        val map2 = createSampleMap("Map B", 20f, createdAt = 2000L)
        val map3 = createSampleMap("Map C", 30f, createdAt = 3000L)

        repository.saveMap(map1)
        repository.saveMap(map2)
        repository.saveMap(map3)

        val allMaps = repository.getAllMaps()
        assertEquals(3, allMaps.size)
        // Should be descending by createdAt: Map C, Map B, Map A
        assertEquals("Map C", allMaps[0].name)
        assertEquals("Map B", allMaps[1].name)
        assertEquals("Map A", allMaps[2].name)
    }

    @Test
    fun testRenameMap() {
        val map = createSampleMap("Old Name", 15f)
        repository.saveMap(map)

        val renamed = repository.renameMap(map.id, "New Name")
        assertTrue(renamed)

        val retrieved = repository.getMapById(map.id)
        assertNotNull(retrieved)
        assertEquals("New Name", retrieved!!.name)
    }

    @Test
    fun testDeleteMap() {
        val map = createSampleMap("To Delete", 5f)
        repository.saveMap(map)
        assertNotNull(repository.getMapById(map.id))

        val deleted = repository.deleteMap(map.id)
        assertTrue(deleted)
        assertNull(repository.getMapById(map.id))
    }

    @Test
    fun testGetMapsByBuildingOrderedByFloor() {
        val f2 = createSampleMap("Floor 2", 20f, buildingId = "block-a", floorId = "floor-2", floorLabel = "Floor 2", floorNumber = 2)
        val b1 = createSampleMap("Basement", 15f, buildingId = "block-a", floorId = "floor--1", floorLabel = "Basement 1", floorNumber = -1)
        val f1 = createSampleMap("Floor 1", 25f, buildingId = "block-a", floorId = "floor-1", floorLabel = "Floor 1", floorNumber = 1)
        val other = createSampleMap("Other Bldg", 10f, buildingId = "block-b", floorId = "floor-1", floorLabel = "Floor 1", floorNumber = 1)

        repository.saveMap(f2)
        repository.saveMap(b1)
        repository.saveMap(f1)
        repository.saveMap(other)

        val blockAFloors = repository.getMapsByBuilding("block-a")
        assertEquals(3, blockAFloors.size)
        assertEquals(-1, blockAFloors[0].floorNumber)
        assertEquals(1, blockAFloors[1].floorNumber)
        assertEquals(2, blockAFloors[2].floorNumber)

        val grouped = repository.getMapsGroupedByBuilding()
        assertEquals(2, grouped.size)
        assertEquals(3, grouped["block-a"]?.size)
        assertEquals(1, grouped["block-b"]?.size)
    }

    @Test
    fun testResolveFloorLabelAndConflictDetection() {
        val f1 = createSampleMap("Ground", 10f, buildingId = "bldg-1", floorId = "floor-0", floorLabel = "Main Lobby", floorNumber = 0)
        val f2 = createSampleMap("Upper", 10f, buildingId = "bldg-1", floorId = "floor-2", floorLabel = "Science Wing", floorNumber = 2)
        val maps = listOf(f1, f2)

        assertEquals("Main Lobby", resolveFloorLabel("floor-0", maps))
        assertEquals("Science Wing", resolveFloorLabel("floor-2", maps))
        assertEquals("Basement 1", resolveFloorLabel("floor--1", maps))
        assertEquals("Floor 5", resolveFloorLabel("floor-5", maps))

        // Different id, same building + floor => conflict detected
        val duplicate = createSampleMap("Duplicate", 12f, buildingId = "bldg-1", floorId = "floor-2", floorLabel = "Floor 2", floorNumber = 2)
        val conflict = findConflictingFloorMap(maps, duplicate)
        assertNotNull(conflict)
        assertEquals(f2.id, conflict!!.id)

        // Updating the same map id => no conflict
        assertNull(findConflictingFloorMap(maps, f2.copy(name = "Upper Updated")))

        // Same floorId in different building => no conflict
        val otherBuilding = createSampleMap("Other", 12f, buildingId = "bldg-2", floorId = "floor-2", floorLabel = "Floor 2", floorNumber = 2)
        assertNull(findConflictingFloorMap(maps, otherBuilding))
    }

    @Test
    fun testReplacingFloorMapKeepsBuildingFloorListClean() {
        val original = createSampleMap("Old F2", 10f, buildingId = "block-a", floorId = "floor-2", floorLabel = "Floor 2", floorNumber = 2)
        val replacement = createSampleMap("New F2", 18f, buildingId = "block-a", floorId = "floor-2", floorLabel = "Lab Floor", floorNumber = 2)

        repository.saveMap(original)
        assertEquals(1, repository.getMapsByBuilding("block-a").size)

        // Simulate MapResultScreen onReplaceFloorMap flow
        repository.deleteMap(original.id)
        repository.saveMap(replacement)

        val floors = repository.getMapsByBuilding("block-a")
        assertEquals(1, floors.size)
        assertEquals(replacement.id, floors[0].id)
        assertEquals("Lab Floor", floors[0].floorLabel)
        assertEquals(18f, floors[0].totalDistanceMeters, 0.01f)
    }

    @Test
    fun testClearReverseConnectorLinkRemovesMatchingAndPreservesUnrelated() {
        val stairsF1 = BuildingNode(
            id = "stairs-f1",
            name = "Main Stairs",
            type = SemanticNodeType.STAIRS,
            x = 0f,
            z = 5f,
            floorId = "floor-1",
            connectedFloorId = "floor-2",
            connectedNodeId = "stairs-f2"
        )
        val stairsF2 = BuildingNode(
            id = "stairs-f2",
            name = "Main Stairs",
            type = SemanticNodeType.STAIRS,
            x = 0f,
            z = 5f,
            floorId = "floor-2",
            connectedFloorId = "floor-1",
            connectedNodeId = "stairs-f1"
        )
        val unrelatedLiftF2 = BuildingNode(
            id = "lift-f2",
            name = "East Lift",
            type = SemanticNodeType.ELEVATOR,
            x = 5f,
            z = 10f,
            floorId = "floor-2",
            connectedFloorId = "floor-3",
            connectedNodeId = "lift-f3"
        )

        val baseF2 = createSampleMap(
            "Floor 2",
            15f,
            buildingId = "bldg-a",
            floorId = "floor-2",
            floorLabel = "Floor 2",
            floorNumber = 2
        )
        val floor2Nodes = listOf(stairsF2, unrelatedLiftF2)
        val floor2 = baseF2.copy(
            buildingNodes = floor2Nodes,
            navigationEdges = buildUnifiedNavigationEdges(baseF2.nodes, baseF2.segments, floor2Nodes)
        )
        repository.saveMap(floor2)

        // Confirm both cross-floor edges exist before clearing
        assertTrue(floor2.navigationEdges.any { it.fromNodeId == "stairs-f2" && it.toNodeId == "stairs-f1" })
        assertTrue(floor2.navigationEdges.any { it.fromNodeId == "lift-f2" && it.toNodeId == "lift-f3" })

        val loadedF2 = repository.getMapById(floor2.id)!!
        val unlinkedF2 = clearReverseConnectorLink(
            targetMap = loadedF2,
            sourceNodeId = stairsF1.id,
            sourceFloorId = "floor-1",
            expectedTargetNodeId = stairsF2.id
        )
        repository.saveMap(unlinkedF2)

        val reloaded = repository.getMapById(floor2.id)!!
        val updatedStairs = reloaded.buildingNodes.first { it.id == "stairs-f2" }
        val updatedLift = reloaded.buildingNodes.first { it.id == "lift-f2" }

        // Matching reverse link cleared
        assertNull(updatedStairs.connectedFloorId)
        assertNull(updatedStairs.connectedNodeId)
        assertFalse(reloaded.navigationEdges.any {
            (it.fromNodeId == "stairs-f2" && it.toNodeId == "stairs-f1") ||
                (it.fromNodeId == "stairs-f1" && it.toNodeId == "stairs-f2")
        })
        // Local corridor attachment edge for stairs-f2 still intact
        assertTrue(reloaded.navigationEdges.any {
            it.fromNodeId == "stairs-f2" && it.toNodeId.startsWith("corridor-")
        })

        // Unrelated connector completely preserved
        assertEquals("floor-3", updatedLift.connectedFloorId)
        assertEquals("lift-f3", updatedLift.connectedNodeId)
        assertTrue(reloaded.navigationEdges.any { it.fromNodeId == "lift-f2" && it.toNodeId == "lift-f3" })
    }

    @Test
    fun testClearReverseConnectorLinkHandlesMissingOrDeletedTargetSafely() {
        val baseF2 = createSampleMap(
            "Floor 2",
            15f,
            buildingId = "bldg-a",
            floorId = "floor-2",
            floorLabel = "Floor 2",
            floorNumber = 2
        )
        val liftF2 = BuildingNode(
            id = "lift-f2",
            name = "Lift A",
            type = SemanticNodeType.ELEVATOR,
            x = 0f,
            z = 5f,
            floorId = "floor-2",
            connectedFloorId = "floor-3",
            connectedNodeId = "lift-f3"
        )
        val floor2 = baseF2.copy(
            buildingNodes = listOf(liftF2),
            navigationEdges = buildUnifiedNavigationEdges(baseF2.nodes, baseF2.segments, listOf(liftF2))
        )

        // Source node does not match any node on floor 2 (already deleted / missing)
        val result = clearReverseConnectorLink(
            targetMap = floor2,
            sourceNodeId = "deleted-node-id",
            sourceFloorId = "floor-1",
            expectedTargetNodeId = "missing-target-id"
        )
        assertEquals(floor2, result)
        assertEquals("floor-3", result.buildingNodes.first().connectedFloorId)
        assertEquals("lift-f3", result.buildingNodes.first().connectedNodeId)

        // Calling again after already clearing is also a safe no-op
        val clearedOnce = clearReverseConnectorLink(
            targetMap = floor2,
            sourceNodeId = "lift-f3",
            sourceFloorId = "floor-3",
            expectedTargetNodeId = "lift-f2"
        )
        assertNull(clearedOnce.buildingNodes.first().connectedFloorId)
        val clearedTwice = clearReverseConnectorLink(
            targetMap = clearedOnce,
            sourceNodeId = "lift-f3",
            sourceFloorId = "floor-3",
            expectedTargetNodeId = "lift-f2"
        )
        assertEquals(clearedOnce, clearedTwice)
    }

    private fun createSampleMap(
        name: String,
        totalDistance: Float,
        createdAt: Long = System.currentTimeMillis(),
        buildingId: String = IndoorMap.DEFAULT_BUILDING_ID,
        floorId: String = IndoorMap.DEFAULT_FLOOR_ID,
        floorLabel: String = IndoorMap.DEFAULT_FLOOR_LABEL,
        floorNumber: Int = IndoorMap.DEFAULT_FLOOR_NUMBER
    ): IndoorMap {
        val nodes = listOf(
            MapNode(0, 0f, 0f, NodeType.START, "Entrance"),
            MapNode(1, 0f, 10f, NodeType.TURN_RIGHT, "Right Turn"),
            MapNode(2, 5f, 10f, NodeType.END, "Exit")
        )
        val segments = listOf(
            PathSegment(0, 0, 1, 10f, 0f),
            PathSegment(1, 1, 2, 5f, 1.57f)
        )
        return IndoorMap(
            name = name,
            createdAt = createdAt,
            nodes = nodes,
            segments = segments,
            totalDistanceMeters = totalDistance,
            directDistanceMeters = 11.18f,
            buildingId = buildingId,
            floorId = floorId,
            floorLabel = floorLabel,
            floorNumber = floorNumber
        )
    }
}
