package com.indoornav.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.indoornav.data.IndoorMap
import com.indoornav.data.buildUnifiedNavigationEdges
import com.indoornav.data.clearReverseConnectorLink
import com.indoornav.data.repository.MapRepository
import com.indoornav.tracking.PoseTracker

sealed interface AppScreen {
    data object Home : AppScreen
    data object Mapping : AppScreen
    data class MapResult(val map: IndoorMap) : AppScreen
    data object SavedMaps : AppScreen
    data class SavedMapDetail(val map: IndoorMap) : AppScreen
}

class MainActivity : ComponentActivity() {

    private lateinit var poseTracker: PoseTracker
    private lateinit var mapRepository: MapRepository

    private var currentScreen by mutableStateOf<AppScreen>(AppScreen.Home)
    private var hasCameraPermission by mutableStateOf(false)
    private var savedMapsList by mutableStateOf<List<IndoorMap>>(emptyList())

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted && currentScreen is AppScreen.Mapping) {
            poseTracker.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        poseTracker = PoseTracker(this)
        mapRepository = MapRepository(this)
        savedMapsList = mapRepository.getAllMaps()

        hasCameraPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0C1017)
                ) {
                    when (val screen = currentScreen) {
                        AppScreen.Home -> {
                            HomeScreen(
                                onNewMapClick = {
                                    if (!hasCameraPermission) {
                                        requestPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                    currentScreen = AppScreen.Mapping
                                    if (hasCameraPermission) {
                                        poseTracker.start()
                                    }
                                },
                                onSavedMapsClick = {
                                    savedMapsList = mapRepository.getAllMaps()
                                    currentScreen = AppScreen.SavedMaps
                                }
                            )
                        }
                        AppScreen.Mapping -> {
                            if (hasCameraPermission) {
                                MappingScreen(
                                    poseTracker = poseTracker,
                                    existingMaps = savedMapsList,
                                    onBackClick = {
                                        poseTracker.resetMapping()
                                        poseTracker.pause()
                                        currentScreen = AppScreen.Home
                                    },
                                    onFinishMapping = { completedMap ->
                                        poseTracker.pause()
                                        currentScreen = AppScreen.MapResult(completedMap)
                                    }
                                )
                            } else {
                                CameraPermissionPrompt(
                                    onRequestPermission = {
                                        requestPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                )
                            }
                        }
                        is AppScreen.MapResult -> {
                            val buildingFloors = mapRepository.getMapsByBuilding(screen.map.buildingId)
                            MapResultScreen(
                                indoorMap = screen.map,
                                buildingFloors = buildingFloors,
                                allSavedMaps = savedMapsList,
                                onSelectFloor = { floorMap ->
                                    currentScreen = AppScreen.MapResult(floorMap)
                                },
                                onSaveMap = { updatedMap ->
                                    mapRepository.saveMap(updatedMap)
                                    savedMapsList = mapRepository.getAllMaps()
                                },
                                onReplaceFloorMap = { oldId, updatedMap ->
                                    mapRepository.deleteMap(oldId)
                                    mapRepository.saveMap(updatedMap)
                                    savedMapsList = mapRepository.getAllMaps()
                                },
                                onLinkConnectorBidirectional = { targetMap, targetNodeId, fromFloorId, fromNodeId ->
                                    linkTargetConnector(targetMap, targetNodeId, fromFloorId, fromNodeId)
                                },
                                onUnlinkConnectorBidirectional = { bldgId, targetFloorId, sourceNodeId, sourceFloorId, expectedTargetNodeId ->
                                    unlinkTargetConnector(bldgId, targetFloorId, sourceNodeId, sourceFloorId, expectedTargetNodeId)
                                },
                                onDiscard = {
                                    poseTracker.resetMapping()
                                    currentScreen = AppScreen.Home
                                }
                            )
                        }
                        AppScreen.SavedMaps -> {
                            SavedMapsScreen(
                                maps = savedMapsList,
                                onBackClick = { currentScreen = AppScreen.Home },
                                onViewMap = { map -> currentScreen = AppScreen.SavedMapDetail(map) },
                                onRenameMap = { id, newName ->
                                    mapRepository.renameMap(id, newName)
                                    savedMapsList = mapRepository.getAllMaps()
                                },
                                onDeleteMap = { id ->
                                    mapRepository.deleteMap(id)
                                    savedMapsList = mapRepository.getAllMaps()
                                }
                            )
                        }
                        is AppScreen.SavedMapDetail -> {
                            val buildingFloors = mapRepository.getMapsByBuilding(screen.map.buildingId)
                            MapResultScreen(
                                indoorMap = screen.map,
                                buildingFloors = buildingFloors,
                                allSavedMaps = savedMapsList,
                                onSelectFloor = { floorMap ->
                                    currentScreen = AppScreen.SavedMapDetail(floorMap)
                                },
                                onSaveMap = { updatedMap ->
                                    mapRepository.saveMap(updatedMap)
                                    savedMapsList = mapRepository.getAllMaps()
                                },
                                onReplaceFloorMap = { oldId, updatedMap ->
                                    mapRepository.deleteMap(oldId)
                                    mapRepository.saveMap(updatedMap)
                                    savedMapsList = mapRepository.getAllMaps()
                                },
                                onLinkConnectorBidirectional = { targetMap, targetNodeId, fromFloorId, fromNodeId ->
                                    linkTargetConnector(targetMap, targetNodeId, fromFloorId, fromNodeId)
                                },
                                onUnlinkConnectorBidirectional = { bldgId, targetFloorId, sourceNodeId, sourceFloorId, expectedTargetNodeId ->
                                    unlinkTargetConnector(bldgId, targetFloorId, sourceNodeId, sourceFloorId, expectedTargetNodeId)
                                },
                                onDiscard = {
                                    savedMapsList = mapRepository.getAllMaps()
                                    currentScreen = AppScreen.SavedMaps
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasCameraPermission && currentScreen is AppScreen.Mapping) {
            poseTracker.start()
        }
    }

    override fun onPause() {
        super.onPause()
        poseTracker.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        poseTracker.stop()
    }

    private fun linkTargetConnector(
        targetMap: IndoorMap,
        targetNodeId: String,
        fromFloorId: String,
        fromNodeId: String
    ) {
        val updatedNodes = targetMap.buildingNodes.map {
            if (it.id == targetNodeId) {
                it.copy(connectedFloorId = fromFloorId, connectedNodeId = fromNodeId)
            } else it
        }
        val updatedEdges = buildUnifiedNavigationEdges(
            nodes = targetMap.nodes,
            segments = targetMap.segments,
            buildingNodes = updatedNodes,
            existingEdges = targetMap.navigationEdges
        )
        mapRepository.saveMap(
            targetMap.copy(
                buildingNodes = updatedNodes,
                navigationEdges = updatedEdges
            )
        )
        savedMapsList = mapRepository.getAllMaps()
    }

    private fun unlinkTargetConnector(
        buildingId: String,
        targetFloorId: String?,
        sourceNodeId: String,
        sourceFloorId: String,
        expectedTargetNodeId: String?
    ) {
        val buildingMaps = mapRepository.getMapsByBuilding(buildingId)
        val candidates = if (!targetFloorId.isNullOrBlank()) {
            val exactFloor = buildingMaps.filter { it.floorId == targetFloorId }
            exactFloor.ifEmpty { buildingMaps }
        } else {
            buildingMaps
        }

        var changed = false
        for (targetMap in candidates) {
            if (targetMap.floorId == sourceFloorId) continue
            val updated = clearReverseConnectorLink(
                targetMap = targetMap,
                sourceNodeId = sourceNodeId,
                sourceFloorId = sourceFloorId,
                expectedTargetNodeId = expectedTargetNodeId
            )
            if (updated != targetMap) {
                mapRepository.saveMap(updated)
                changed = true
            }
        }
        if (changed) {
            savedMapsList = mapRepository.getAllMaps()
        }
    }
}

@Composable
private fun CameraPermissionPrompt(onRequestPermission: () -> Unit) {
    androidx.compose.foundation.layout.Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
    ) {
        Text(
            text = "Camera Permission Required",
            fontSize = 20.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            color = Color.White
        )
        androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "ARCore requires camera access to track 6DoF camera poses and map your walking path.",
            color = Color.LightGray,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(24.dp))
        androidx.compose.material3.Button(onClick = onRequestPermission) {
            Text("Grant Camera Permission")
        }
    }
}
