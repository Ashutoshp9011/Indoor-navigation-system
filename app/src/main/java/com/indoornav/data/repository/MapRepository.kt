package com.indoornav.data.repository

import android.content.Context
import android.util.Log
import com.indoornav.data.IndoorMap
import org.json.JSONObject
import java.io.File

/**
 * Local offline repository for persisting and managing IndoorMap files.
 * Maps are stored as JSON files in app-internal private storage.
 */
class MapRepository(
    private val context: Context? = null,
    private val baseDir: File = context?.filesDir ?: File(System.getProperty("java.io.tmpdir"), "indoornav_maps")
) {

    private val mapsDir: File
        get() = File(baseDir, "saved_maps").apply {
            if (!exists()) mkdirs()
        }

    fun saveMap(map: IndoorMap): Boolean {
        return try {
            val file = File(mapsDir, "${map.id}.json")
            file.writeText(map.toJson().toString(2))
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving map ${map.id}", e)
            false
        }
    }

    fun getAllMaps(): List<IndoorMap> {
        return try {
            val files = mapsDir.listFiles { _, name -> name.endsWith(".json") } ?: emptyArray()
            files.mapNotNull { file ->
                try {
                    val content = file.readText()
                    IndoorMap.fromJson(JSONObject(content))
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse map file ${file.name}", e)
                    null
                }
            }.sortedByDescending { it.createdAt }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading maps directory", e)
            emptyList()
        }
    }

    fun getMapById(id: String): IndoorMap? {
        return try {
            val file = File(mapsDir, "$id.json")
            if (!file.exists()) return null
            IndoorMap.fromJson(JSONObject(file.readText()))
        } catch (e: Exception) {
            Log.e(TAG, "Error reading map $id", e)
            null
        }
    }

    fun renameMap(id: String, newName: String): Boolean {
        val existing = getMapById(id) ?: return false
        val updated = existing.copy(name = newName)
        return saveMap(updated)
    }

    fun deleteMap(id: String): Boolean {
        return try {
            val file = File(mapsDir, "$id.json")
            if (file.exists()) file.delete() else false
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting map $id", e)
            false
        }
    }

    /**
     * Returns all floor maps belonging to the given buildingId, ordered by floor number.
     */
    fun getMapsByBuilding(buildingId: String): List<IndoorMap> {
        return getAllMaps()
            .filter { it.buildingId == buildingId }
            .sortedWith(compareBy<IndoorMap> { it.floorNumber }.thenByDescending { it.createdAt })
    }

    /**
     * Groups all saved maps by buildingId, with each building's floors sorted by floor number.
     */
    fun getMapsGroupedByBuilding(): Map<String, List<IndoorMap>> {
        return getAllMaps()
            .groupBy { it.buildingId }
            .mapValues { (_, floors) ->
                floors.sortedWith(compareBy<IndoorMap> { it.floorNumber }.thenByDescending { it.createdAt })
            }
    }

    companion object {
        private const val TAG = "MapRepository"
    }
}
