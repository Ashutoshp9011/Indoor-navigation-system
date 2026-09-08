package com.indoornav.data.repository

import com.indoornav.data.IndoorMap
import com.indoornav.data.MapNode
import com.indoornav.data.NodeType
import com.indoornav.data.PathSegment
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

    private fun createSampleMap(
        name: String,
        totalDistance: Float,
        createdAt: Long = System.currentTimeMillis()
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
            directDistanceMeters = 11.18f
        )
    }
}
