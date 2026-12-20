package com.indoornav.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.indoornav.data.BuildingNode
import com.indoornav.data.CorridorSide
import com.indoornav.data.IndoorMap
import com.indoornav.data.RoomSize
import com.indoornav.data.SemanticNodeType
import com.indoornav.tracking.CameraGLSurfaceView
import com.indoornav.tracking.PoseTracker
import com.indoornav.tracking.TrackingStatus

@Composable
fun MappingScreen(
    poseTracker: PoseTracker,
    existingMaps: List<IndoorMap> = emptyList(),
    onBackClick: () -> Unit,
    onFinishMapping: (IndoorMap) -> Unit
) {
    val state by poseTracker.state.collectAsState()
    val activity = LocalContext.current as Activity

    var isMapExpanded by remember { mutableStateOf(false) }

    // Node placement dialog flow state
    var showTypeDialog by remember { mutableStateOf(false) }
    var showDetailsDialog by remember { mutableStateOf(false) }
    var selectedType by remember { mutableStateOf<SemanticNodeType?>(null) }
    var selectedSide by remember { mutableStateOf<CorridorSide?>(null) }
    var selectedRoomSize by remember { mutableStateOf(RoomSize.MEDIUM) }
    var nodeNameInput by remember { mutableStateOf("") }
    var connectedFloorInput by remember { mutableStateOf("") }
    var connectedNodeIdInput by remember { mutableStateOf<String?>(null) }

    // Branch / Junction / Connect selector dialog state
    var showBranchDialog by remember { mutableStateOf(false) }

    // Expanded map node selection & editing state
    var selectedMapNode by remember { mutableStateOf<BuildingNode?>(null) }
    var editingMapNode by remember { mutableStateOf<BuildingNode?>(null) }
    var editNameInput by remember { mutableStateOf("") }
    var editSideInput by remember { mutableStateOf<CorridorSide?>(null) }
    var editRoomSizeInput by remember { mutableStateOf(RoomSize.MEDIUM) }
    var editConnectedFloorInput by remember { mutableStateOf("") }
    var editConnectedNodeIdInput by remember { mutableStateOf<String?>(null) }

    // Floor selector dialog state
    var showFloorDialog by remember { mutableStateOf(false) }
    var buildingInput by remember { mutableStateOf(state.buildingId) }
    var floorNumberInput by remember { mutableIntStateOf(state.floorNumber) }
    var floorLabelInput by remember { mutableStateOf(state.floorLabel) }

    val existingBuildings = remember(existingMaps) {
        existingMaps.map { it.buildingId }.distinct().sorted()
    }

    val availableTargetFloors = remember(existingMaps, state.buildingId, state.floorId) {
        existingMaps
            .filter { it.buildingId == state.buildingId && it.floorId != state.floorId }
            .distinctBy { it.floorId }
            .sortedBy { it.floorNumber }
    }

    val floorLabelsById = remember(existingMaps, state.buildingId) {
        existingMaps
            .filter { it.buildingId == state.buildingId }
            .associate { it.floorId to it.floorLabel }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Primary View: Fullscreen AR Camera Feed
        AndroidView(
            factory = { CameraGLSurfaceView(activity, poseTracker) },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Header & Tracking Status
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 16.dp, start = 16.dp, end = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Back button
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        .clickable { onBackClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "←", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }

                // Active Floor Pill (tap to edit building / floor)
                Box(
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFF00E5FF).copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .clickable {
                            buildingInput = state.buildingId
                            floorNumberInput = state.floorNumber
                            floorLabelInput = state.floorLabel
                            showFloorDialog = true
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = state.floorLabel,
                        color = Color(0xFF80D8FF),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Tracking Status Badge
                TrackingStatusBadge(
                    status = state.trackingStatus,
                    message = state.statusMessage
                )
            }

            // Tracking Paused Banner
            AnimatedVisibility(
                visible = state.isPaused,
                enter = slideInVertically(),
                exit = slideOutVertically()
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xDDF57C00)
                    )
                ) {
                    Text(
                        text = state.pauseMessage
                            ?: "Tracking paused. Move the phone slowly so ARCore can understand the environment.",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // HUD Distance Readout Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xCC101520)
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (state.isMapping) {
                        Text(
                            text = "CURRENT SEGMENT",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF80D8FF),
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = String.format("Distance: %.2f m", state.currentSegmentDistance),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Text(
                                text = String.format("Total: %.2f m", state.totalPathDistance),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFB0BEC5)
                            )
                            Text(text = "•", color = Color.Gray, fontSize = 13.sp)
                            Text(
                                text = String.format("Direct: %.2f m", state.directDistance),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFB0BEC5)
                            )
                            Text(text = "•", color = Color.Gray, fontSize = 13.sp)
                            Text(
                                text = "Rooms: ${state.buildingNodes.count { it.type == SemanticNodeType.ROOM }}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF80CBC4)
                            )
                        }
                    } else {
                        Text(
                            text = "READY TO MAP",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF69F0AE)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Distance: 0.00 m",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Point camera forward and press START",
                            fontSize = 12.sp,
                            color = Color(0xFFB0BEC5)
                        )
                    }
                }
            }
        }

        // 3. Real-time 2D Map Overlay (Picture-in-Picture or Expanded)
        if (state.isMapping || state.nodes.isNotEmpty()) {
            Box(
                modifier = if (isMapExpanded) {
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.85f))
                        .padding(horizontal = 16.dp, vertical = 28.dp)
                } else {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 220.dp)
                        .size(width = 164.dp, height = 190.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(2.dp, Color(0xFF00E5FF).copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                }
            ) {
                Realtime2DMapView(
                    nodes = state.nodes,
                    segments = state.segments,
                    currentPosition = state.currentPosition,
                    currentHeading = state.currentHeading,
                    isMapping = state.isMapping,
                    buildingNodes = state.buildingNodes,
                    navigationEdges = state.navigationEdges,
                    enableGestures = isMapExpanded,
                    floorLabel = if (isMapExpanded) state.floorLabel else null,
                    activeAnchorNodeId = state.currentAnchorNodeId,
                    floorLabelsById = floorLabelsById,
                    selectedNodeId = if (isMapExpanded) selectedMapNode?.id else null,
                    onBuildingNodeClick = if (isMapExpanded) { node -> selectedMapNode = node } else null,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                )

                // Quick Edit/Delete bar when a feature is tapped in the expanded 2D map
                if (isMapExpanded) {
                    selectedMapNode?.let { node ->
                        Card(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 44.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xEE1E293B))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = node.name,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = buildString {
                                            append(node.type.name)
                                            node.side?.let { append(" • ${it.name}") }
                                            node.roomSize?.let { append(" • ${it.widthMeters.toInt()}×${it.depthMeters.toInt()}m") }
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Edit",
                                        color = Color(0xFF38BDF8),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable {
                                                editingMapNode = node
                                                editNameInput = node.name
                                                editSideInput = node.side
                                                editRoomSizeInput = node.roomSize ?: RoomSize.MEDIUM
                                                editConnectedFloorInput = node.connectedFloorId.orEmpty()
                                                editConnectedNodeIdInput = node.connectedNodeId
                                            }
                                            .padding(4.dp)
                                    )
                                    Text(
                                        text = "Delete",
                                        color = Color(0xFFF87171),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable {
                                                poseTracker.removeBuildingNode(node.id)
                                                selectedMapNode = null
                                            }
                                            .padding(4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Expand / Collapse overlay button
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color(0xCC0F172A), CircleShape)
                        .clickable {
                            isMapExpanded = !isMapExpanded
                            if (!isMapExpanded) selectedMapNode = null
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (isMapExpanded) "✕" else "⤢",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!isMapExpanded) {
                    Text(
                        text = "2D Floor Plan",
                        color = Color(0xFF0F172A),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }

        // 4. Bottom Controls
        if (!isMapExpanded) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xEE0A0D14))
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 20.dp)
            ) {
                if (!state.isMapping) {
                    // START Button
                    Button(
                        onClick = {
                            val started = poseTracker.startMapping()
                            if (!started) {
                                poseTracker.start()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00E5FF),
                            contentColor = Color.Black
                        )
                    ) {
                        Text(
                            text = "START",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                } else {
                    // Active Mapping Controls
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Add Node + Branch row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = {
                                    selectedType = null
                                    selectedSide = null
                                    selectedRoomSize = RoomSize.MEDIUM
                                    nodeNameInput = ""
                                    connectedFloorInput = ""
                                    connectedNodeIdInput = null
                                    showTypeDialog = true
                                },
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF0D9488),
                                    contentColor = Color.White
                                )
                            ) {
                                Text(
                                    text = "+ ADD NODE",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = { showBranchDialog = true },
                                enabled = state.nodes.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF475569),
                                    contentColor = Color.White
                                )
                            ) {
                                Text(
                                    text = "⑂ BRANCH",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Turn Buttons Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = { poseTracker.turnLeft() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF1E293B),
                                    contentColor = Color(0xFFFFD54F)
                                ),
                                border = BorderStroke(
                                    1.5.dp,
                                    Brush.linearGradient(listOf(Color(0xFFFFD54F), Color(0xFFFFB300)))
                                )
                            ) {
                                Text(
                                    text = "← LEFT",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = { poseTracker.turnRight() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF1E293B),
                                    contentColor = Color(0xFFFFD54F)
                                ),
                                border = BorderStroke(
                                    1.5.dp,
                                    Brush.linearGradient(listOf(Color(0xFFFFB300), Color(0xFFFFD54F)))
                                )
                            ) {
                                Text(
                                    text = "RIGHT →",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // FINISH Button
                        Button(
                            onClick = {
                                val map = poseTracker.finishMapping(state.floorLabel)
                                if (map != null) {
                                    onFinishMapping(map)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFEF5350),
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = "FINISH",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    // Dialog 1: Select Building Node Type
    if (showTypeDialog) {
        AlertDialog(
            onDismissRequest = { showTypeDialog = false },
            title = { Text("Add Building Node") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Choose the feature at your current corridor position:")
                    val options = listOf(
                        SemanticNodeType.ROOM to "Room (Left / Right of corridor)",
                        SemanticNodeType.DOOR to "Door (Connects room & corridor)",
                        SemanticNodeType.JUNCTION to "Junction (3+ corridor branches)",
                        SemanticNodeType.STAIRS to "Stairs (Floor connection)",
                        SemanticNodeType.ELEVATOR to "Elevator (Floor connection)",
                        SemanticNodeType.POI to "Point of Interest",
                        SemanticNodeType.ENTRANCE to "Entrance",
                        SemanticNodeType.EXIT to "Exit"
                    )
                    options.forEach { (type, label) ->
                        Button(
                            onClick = {
                                selectedType = type
                                nodeNameInput = when (type) {
                                    SemanticNodeType.ROOM -> ""
                                    SemanticNodeType.DOOR -> "Door"
                                    SemanticNodeType.JUNCTION -> "Junction ${state.buildingNodes.count { it.type == SemanticNodeType.JUNCTION } + 1}"
                                    SemanticNodeType.STAIRS -> "Stairs"
                                    SemanticNodeType.ELEVATOR -> "Elevator"
                                    SemanticNodeType.ENTRANCE -> "Entrance"
                                    SemanticNodeType.EXIT -> "Exit"
                                    SemanticNodeType.POI -> ""
                                }
                                selectedSide = if (type == SemanticNodeType.ROOM) CorridorSide.RIGHT else null
                                showTypeDialog = false
                                showDetailsDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showTypeDialog = false }) {
                    Text("CANCEL")
                }
            }
        )
    }

    // Dialog 2: Node Details (Name, Side, Size, Connected Floor)
    if (showDetailsDialog && selectedType != null) {
        val nodeType = selectedType!!
        val isRoom = nodeType == SemanticNodeType.ROOM
        val isVerticalLink = nodeType == SemanticNodeType.STAIRS || nodeType == SemanticNodeType.ELEVATOR

        AlertDialog(
            onDismissRequest = {
                showDetailsDialog = false
                selectedType = null
            },
            title = {
                Text(
                    when (nodeType) {
                        SemanticNodeType.ROOM -> "Add Room"
                        SemanticNodeType.DOOR -> "Add Door"
                        SemanticNodeType.JUNCTION -> "Add Junction"
                        SemanticNodeType.STAIRS -> "Add Stairs"
                        SemanticNodeType.ELEVATOR -> "Add Elevator"
                        SemanticNodeType.ENTRANCE -> "Add Entrance"
                        SemanticNodeType.EXIT -> "Add Exit"
                        SemanticNodeType.POI -> "Add Point of Interest"
                    }
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = nodeNameInput,
                        onValueChange = { nodeNameInput = it },
                        label = {
                            Text(if (isRoom) "Room Name (e.g. Lab 101)" else "Name / Label")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (isRoom || nodeType == SemanticNodeType.DOOR || nodeType == SemanticNodeType.POI || isVerticalLink) {
                        Text(
                            text = if (isRoom) "Corridor Side (required)" else "Corridor Side (optional)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(CorridorSide.LEFT, CorridorSide.RIGHT).forEach { side ->
                                val isSelected = selectedSide == side
                                if (isSelected) {
                                    Button(
                                        onClick = { selectedSide = side },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(side.name)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { selectedSide = side },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(side.name)
                                    }
                                }
                            }
                        }
                    }

                    if (isRoom) {
                        Text(
                            text = "Room Size",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RoomSize.entries.forEach { size ->
                                val isSelected = selectedRoomSize == size
                                val label = "${size.name.lowercase().replaceFirstChar { it.uppercase() }}\n${size.widthMeters.toInt()}×${size.depthMeters.toInt()}m"
                                if (isSelected) {
                                    Button(
                                        onClick = { selectedRoomSize = size },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(label, fontSize = 11.sp, textAlign = TextAlign.Center)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { selectedRoomSize = size },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(label, fontSize = 11.sp, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }

                    if (isVerticalLink) {
                        OutlinedTextField(
                            value = connectedFloorInput,
                            onValueChange = {
                                connectedFloorInput = it
                                connectedNodeIdInput = null
                            },
                            label = { Text("Connects to Floor ID (e.g. floor-2)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (availableTargetFloors.isNotEmpty()) {
                            Text(
                                text = "Saved floors in ${state.buildingId}:",
                                fontSize = 12.sp,
                                color = Color.Gray
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                availableTargetFloors.take(4).forEach { target ->
                                    val isChosen = connectedFloorInput == target.floorId
                                    if (isChosen) {
                                        Button(
                                            onClick = {
                                                connectedFloorInput = target.floorId
                                                connectedNodeIdInput = null
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("F${target.floorNumber}", fontSize = 11.sp)
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = {
                                                connectedFloorInput = target.floorId
                                                connectedNodeIdInput = null
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("F${target.floorNumber}", fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            val targetFloorMap = availableTargetFloors.firstOrNull {
                                it.floorId == connectedFloorInput.trim()
                            }
                            val matchingConnectors = targetFloorMap?.buildingNodes?.filter {
                                it.type == nodeType
                            }.orEmpty()
                            if (matchingConnectors.isNotEmpty()) {
                                Text(
                                    text = "Link to ${nodeType.name.lowercase()} on ${targetFloorMap!!.floorLabel}:",
                                    fontSize = 12.sp,
                                    color = Color.Gray
                                )
                                matchingConnectors.forEach { targetNode ->
                                    val isPicked = connectedNodeIdInput == targetNode.id
                                    if (isPicked) {
                                        Button(
                                            onClick = { connectedNodeIdInput = targetNode.id },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(targetNode.name)
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { connectedNodeIdInput = targetNode.id },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(targetNode.name)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = nodeNameInput.isNotBlank() && (!isRoom || selectedSide != null),
                    onClick = {
                        poseTracker.addBuildingNode(
                            name = nodeNameInput.trim(),
                            type = nodeType,
                            side = selectedSide,
                            roomSize = if (isRoom) selectedRoomSize else null,
                            connectedFloorId = if (isVerticalLink) connectedFloorInput.trim().ifBlank { null } else null,
                            connectedNodeId = if (isVerticalLink) connectedNodeIdInput else null
                        )
                        showDetailsDialog = false
                        selectedType = null
                    }
                ) {
                    Text("ADD")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDetailsDialog = false
                        selectedType = null
                    }
                ) {
                    Text("CANCEL")
                }
            }
        )
    }

    // Dialog 3: Branch From or Connect To an existing Corridor Node
    if (showBranchDialog) {
        AlertDialog(
            onDismissRequest = { showBranchDialog = false },
            title = { Text("Branch or Connect Corridor") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Branch starts a new corridor from an existing node (marks current end as Dead End). Connect closes a loop or T-join into an existing node.",
                        fontSize = 12.sp
                    )
                    state.nodes.forEach { node ->
                        val isCurrentAnchor = node.id == state.currentAnchorNodeId
                        val alreadyLinked = state.currentAnchorNodeId?.let { anchorId ->
                            state.segments.any {
                                (it.startNodeId == anchorId && it.endNodeId == node.id) ||
                                    (it.startNodeId == node.id && it.endNodeId == anchorId)
                            }
                        } ?: false

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Node ${node.id}: ${node.label.ifBlank { node.type.name }}" +
                                    if (isCurrentAnchor) " (active)" else "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        poseTracker.branchFromNode(node.id)
                                        showBranchDialog = false
                                    },
                                    enabled = !isCurrentAnchor,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Branch", fontSize = 11.sp)
                                }
                                Button(
                                    onClick = {
                                        poseTracker.connectToNode(node.id)
                                        showBranchDialog = false
                                    },
                                    enabled = !isCurrentAnchor && !alreadyLinked,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Connect", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showBranchDialog = false }) {
                    Text("CLOSE")
                }
            }
        )
    }

    // Dialog 3b: Edit a placed BuildingNode directly during mapping
    editingMapNode?.let { node ->
        val isRoom = node.type == SemanticNodeType.ROOM
        val isVertical = node.type == SemanticNodeType.STAIRS || node.type == SemanticNodeType.ELEVATOR
        AlertDialog(
            onDismissRequest = { editingMapNode = null },
            title = { Text("Edit ${node.type.name.lowercase().replaceFirstChar { it.uppercase() }}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = editNameInput,
                        onValueChange = { editNameInput = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isRoom) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(CorridorSide.LEFT, CorridorSide.RIGHT).forEach { side ->
                                val selected = editSideInput == side
                                if (selected) {
                                    Button(onClick = { editSideInput = side }, modifier = Modifier.weight(1f)) {
                                        Text(side.name)
                                    }
                                } else {
                                    OutlinedButton(onClick = { editSideInput = side }, modifier = Modifier.weight(1f)) {
                                        Text(side.name)
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RoomSize.entries.forEach { size ->
                                val selected = editRoomSizeInput == size
                                val label = "${size.widthMeters.toInt()}×${size.depthMeters.toInt()}m"
                                if (selected) {
                                    Button(onClick = { editRoomSizeInput = size }, modifier = Modifier.weight(1f)) {
                                        Text(label, fontSize = 11.sp)
                                    }
                                } else {
                                    OutlinedButton(onClick = { editRoomSizeInput = size }, modifier = Modifier.weight(1f)) {
                                        Text(label, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (isVertical) {
                        OutlinedTextField(
                            value = editConnectedFloorInput,
                            onValueChange = {
                                editConnectedFloorInput = it
                                editConnectedNodeIdInput = null
                            },
                            label = { Text("Target Floor ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = editNameInput.isNotBlank(),
                    onClick = {
                        val updated = poseTracker.updateBuildingNode(
                            nodeId = node.id,
                            name = editNameInput.trim(),
                            side = if (isRoom) editSideInput else node.side,
                            roomSize = if (isRoom) editRoomSizeInput else null,
                            connectedFloorId = if (isVertical) editConnectedFloorInput.trim().ifBlank { null } else null,
                            connectedNodeId = if (isVertical) editConnectedNodeIdInput else null,
                            updateConnectedFloor = isVertical,
                            updateConnectedNode = isVertical
                        )
                        selectedMapNode = updated
                        editingMapNode = null
                    }
                ) {
                    Text("SAVE")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingMapNode = null }) {
                    Text("CANCEL")
                }
            }
        )
    }

    // Dialog 4: Building & Floor Selector
    if (showFloorDialog) {
        AlertDialog(
            onDismissRequest = { showFloorDialog = false },
            title = { Text("Building & Floor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = buildingInput,
                        onValueChange = { buildingInput = it },
                        label = { Text("Building ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (existingBuildings.isNotEmpty()) {
                        Text(
                            text = "Existing buildings:",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            existingBuildings.take(3).forEach { bId ->
                                OutlinedButton(
                                    onClick = { buildingInput = bId },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (bId.length > 10) bId.take(9) + "…" else bId,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = floorLabelInput,
                        onValueChange = { floorLabelInput = it },
                        label = { Text("Floor Label (e.g. Floor 1, Basement)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Floor Number:", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(onClick = {
                                floorNumberInput -= 1
                                floorLabelInput = formatDefaultFloorLabel(floorNumberInput)
                            }) { Text("−") }
                            Text(
                                text = "$floorNumberInput",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(onClick = {
                                floorNumberInput += 1
                                floorLabelInput = formatDefaultFloorLabel(floorNumberInput)
                            }) { Text("+") }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cleanBuilding = buildingInput.trim().ifBlank { IndoorMap.DEFAULT_BUILDING_ID }
                    val cleanFloorId = "floor-$floorNumberInput"
                    val cleanLabel = floorLabelInput.trim().ifBlank { formatDefaultFloorLabel(floorNumberInput) }
                    poseTracker.setFloorInfo(
                        buildingId = cleanBuilding,
                        floorId = cleanFloorId,
                        floorLabel = cleanLabel,
                        floorNumber = floorNumberInput
                    )
                    showFloorDialog = false
                }) {
                    Text("APPLY")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFloorDialog = false }) {
                    Text("CANCEL")
                }
            }
        )
    }
}

private fun formatDefaultFloorLabel(floorNumber: Int): String = when {
    floorNumber == 0 -> "Ground Floor"
    floorNumber < 0 -> "Basement ${-floorNumber}"
    else -> "Floor $floorNumber"
}

@Composable
private fun TrackingStatusBadge(status: TrackingStatus, message: String?) {
    val (label, color) = when (status) {
        TrackingStatus.IDLE -> "INITIALIZING" to Color.LightGray
        TrackingStatus.TRACKING -> "TRACKING" to Color(0xFF66BB6A)
        TrackingStatus.PAUSED -> "PAUSED" to Color(0xFFFFA726)
        TrackingStatus.ERROR -> "ERROR" to Color(0xFFEF5350)
    }

    Box(
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color, CircleShape)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = color,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
