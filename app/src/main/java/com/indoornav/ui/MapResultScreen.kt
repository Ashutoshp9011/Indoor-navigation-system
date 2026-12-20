package com.indoornav.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.indoornav.data.BuildingNode
import com.indoornav.data.CorridorSide
import com.indoornav.data.IndoorMap
import com.indoornav.data.NodeType
import com.indoornav.data.RoomSize
import com.indoornav.data.SemanticNodeType
import com.indoornav.data.Vector2D
import com.indoornav.data.buildUnifiedNavigationEdges
import com.indoornav.data.computeRoomGeometry
import com.indoornav.data.findConflictingFloorMap
import com.indoornav.data.resolveFloorLabel

@Composable
fun MapResultScreen(
    indoorMap: IndoorMap,
    buildingFloors: List<IndoorMap> = emptyList(),
    allSavedMaps: List<IndoorMap> = buildingFloors,
    onSelectFloor: (IndoorMap) -> Unit = {},
    onSaveMap: (IndoorMap) -> Unit,
    onReplaceFloorMap: (String, IndoorMap) -> Unit = { _, updated -> onSaveMap(updated) },
    onLinkConnectorBidirectional: (IndoorMap, String, String, String) -> Unit = { _, _, _, _ -> },
    onUnlinkConnectorBidirectional: (String, String?, String, String, String?) -> Unit = { _, _, _, _, _ -> },
    onDiscard: () -> Unit
) {
    var activeMap by remember(indoorMap.id) { mutableStateOf(indoorMap) }
    var mapName by remember(indoorMap.id) { mutableStateOf(indoorMap.name) }
    var buildingId by remember(indoorMap.id) { mutableStateOf(indoorMap.buildingId) }
    var floorLabel by remember(indoorMap.id) { mutableStateOf(indoorMap.floorLabel) }
    var floorNumber by remember(indoorMap.id) { mutableIntStateOf(indoorMap.floorNumber) }
    var isSaved by remember(indoorMap.id) { mutableStateOf(false) }

    var editingConnectorNode by remember { mutableStateOf<BuildingNode?>(null) }
    var connectorFloorInput by remember { mutableStateOf("") }
    var connectorNodeIdInput by remember { mutableStateOf<String?>(null) }

    var pendingSaveCandidate by remember { mutableStateOf<IndoorMap?>(null) }
    var conflictingFloorMap by remember { mutableStateOf<IndoorMap?>(null) }

    var selectedNode by remember(indoorMap.id) { mutableStateOf<BuildingNode?>(null) }

    var editingFeatureNode by remember { mutableStateOf<BuildingNode?>(null) }
    var editFeatureName by remember { mutableStateOf("") }
    var editFeatureSide by remember { mutableStateOf<CorridorSide?>(null) }
    var editFeatureRoomSize by remember { mutableStateOf(RoomSize.MEDIUM) }
    var deletingFeatureNode by remember { mutableStateOf<BuildingNode?>(null) }

    val nodeMap = remember(activeMap) { activeMap.nodes.associateBy { it.id } }
    val summary = remember(activeMap) { activeMap.summaryCounts() }
    val roomsCount = summary.rooms
    val doorsCount = summary.doors
    val verticalCount = summary.verticalConnectors
    val junctionCount = summary.junctions
    val deadEndCount = summary.deadEnds

    val sortedFloors = remember(buildingFloors, activeMap) {
        val list = if (buildingFloors.any { it.id == activeMap.id }) {
            buildingFloors
        } else {
            buildingFloors + activeMap
        }
        list.distinctBy { it.id }.sortedByDescending { it.floorNumber }
    }

    val floorLabelsById = remember(sortedFloors) {
        sortedFloors.associate { it.floorId to it.floorLabel }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0C1017)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = activeMap.name,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "$buildingId • $floorLabel",
                        fontSize = 12.sp,
                        color = Color(0xFF80D8FF)
                    )
                }

                Text(
                    text = "Close",
                    fontSize = 15.sp,
                    color = Color(0xFF90A4AE),
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clickable { onDiscard() }
                        .padding(8.dp)
                )
            }

            // OpenIndoorMaps-style 2D Floor Plan Canvas with zoom, pan & floor switcher
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(275.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(16.dp))
            ) {
                Realtime2DMapView(
                    nodes = activeMap.nodes,
                    segments = activeMap.segments,
                    currentPosition = Vector2D.ZERO,
                    isMapping = false,
                    buildingNodes = activeMap.buildingNodes,
                    navigationEdges = activeMap.navigationEdges,
                    enableGestures = true,
                    floorLabel = floorLabel,
                    floorLabelsById = floorLabelsById,
                    selectedNodeId = selectedNode?.id,
                    onBuildingNodeClick = { clicked -> selectedNode = clicked },
                    modifier = Modifier.fillMaxSize()
                )

                // Floating vertical floor switcher pills (when building has multiple floors)
                if (sortedFloors.size > 1) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 10.dp)
                            .background(Color.White.copy(alpha = 0.94f), RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(10.dp))
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        sortedFloors.forEach { floor ->
                            val isActive = floor.id == activeMap.id
                            Box(
                                modifier = Modifier
                                    .background(
                                        color = if (isActive) Color(0xFF0284C7) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable {
                                        if (!isActive) {
                                            onSelectFloor(floor)
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "F${floor.floorNumber}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isActive) Color.White else Color(0xFF334155)
                                )
                            }
                        }
                    }
                }
            }

            // Selected building-node quick info strip (tap on map to inspect or jump floors)
            selectedNode?.let { node ->
                val targetFloorMap = node.connectedFloorId?.let { fId ->
                    sortedFloors.firstOrNull { it.floorId == fId && it.id != activeMap.id }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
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
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            val detail = buildString {
                                append(node.type.name)
                                node.side?.let { append(" • ${it.name}") }
                                node.roomSize?.let { append(" • ${it.widthMeters.toInt()}×${it.depthMeters.toInt()}m") }
                                node.connectedFloorId?.let {
                                    append(" • → ${resolveFloorLabel(it, sortedFloors)}")
                                }
                            }
                            Text(
                                text = detail,
                                fontSize = 11.sp,
                                color = Color(0xFF94A3B8)
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (targetFloorMap != null) {
                                Button(
                                    onClick = { onSelectFloor(targetFloorMap) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF0284C7),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Go to F${targetFloorMap.floorNumber}", fontSize = 11.sp)
                                }
                            }
                            Text(
                                text = "Edit",
                                color = Color(0xFF38BDF8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable {
                                        editingFeatureNode = node
                                        editFeatureName = node.name
                                        editFeatureSide = node.side
                                        editFeatureRoomSize = node.roomSize ?: RoomSize.MEDIUM
                                    }
                                    .padding(4.dp)
                            )
                            Text(
                                text = "✕",
                                color = Color(0xFF94A3B8),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable { selectedNode = null }
                                    .padding(4.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Map Name + Building/Floor Input Fields
            OutlinedTextField(
                value = mapName,
                onValueChange = {
                    mapName = it
                    isSaved = false
                },
                label = { Text("Map Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF00E5FF),
                    unfocusedBorderColor = Color(0xFF37474F),
                    focusedLabelColor = Color(0xFF00E5FF),
                    unfocusedLabelColor = Color.Gray,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = buildingId,
                    onValueChange = {
                        buildingId = it
                        isSaved = false
                    },
                    label = { Text("Building ID") },
                    singleLine = true,
                    modifier = Modifier.weight(1.3f),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF00E5FF),
                        unfocusedBorderColor = Color(0xFF37474F),
                        focusedLabelColor = Color(0xFF00E5FF),
                        unfocusedLabelColor = Color.Gray,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                OutlinedTextField(
                    value = floorLabel,
                    onValueChange = {
                        floorLabel = it
                        isSaved = false
                    },
                    label = { Text("Floor Label") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF00E5FF),
                        unfocusedBorderColor = Color(0xFF37474F),
                        focusedLabelColor = Color(0xFF00E5FF),
                        unfocusedLabelColor = Color.Gray,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Floor Number controls (keeps floorId and floorNumber synchronized)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Floor #: $floorNumber  (ID: floor-$floorNumber)",
                    fontSize = 12.sp,
                    color = Color(0xFFB0BEC5)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val oldDefault = defaultLabelForFloor(floorNumber)
                        floorNumber -= 1
                        if (floorLabel.isBlank() || floorLabel == oldDefault) {
                            floorLabel = defaultLabelForFloor(floorNumber)
                        }
                        isSaved = false
                    }) {
                        Text("−", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = {
                        val oldDefault = defaultLabelForFloor(floorNumber)
                        floorNumber += 1
                        if (floorLabel.isBlank() || floorLabel == oldDefault) {
                            floorLabel = defaultLabelForFloor(floorNumber)
                        }
                        isSaved = false
                    }) {
                        Text("+", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Structural Summary Metrics Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF161E2E))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        MetricItem("Path", String.format("%.1f m", activeMap.totalDistanceMeters), Color(0xFF00E5FF))
                        MetricItem("Corridors", "${activeMap.segments.size}", Color(0xFFFFD54F))
                        MetricItem("Rooms", "$roomsCount", Color(0xFF81D4FA))
                        MetricItem("Doors", "$doorsCount", Color(0xFF4FC3F7))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        MetricItem("Direct", String.format("%.1f m", activeMap.directDistanceMeters), Color(0xFFB0BEC5))
                        MetricItem("Junctions", "$junctionCount", Color(0xFFFFB74D))
                        MetricItem("Stairs/Lift", "$verticalCount", Color(0xFFA5B4FC))
                        MetricItem("Dead Ends", "$deadEndCount", Color(0xFFEF5350))
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Breakdown List: Features & Segments
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val visibleFeatures = activeMap.buildingNodes.filter {
                    it.type != SemanticNodeType.DOOR || it.connectedNodeId == null
                }
                if (visibleFeatures.isNotEmpty()) {
                    item {
                        Text(
                            text = "Building Features",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF80D8FF)
                        )
                    }
                    items(visibleFeatures, key = { it.id }) { feature ->
                        val isVertical = feature.type == SemanticNodeType.STAIRS || feature.type == SemanticNodeType.ELEVATOR
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isVertical) {
                                        Modifier.clickable {
                                            editingConnectorNode = feature
                                            connectorFloorInput = feature.connectedFloorId.orEmpty()
                                            connectorNodeIdInput = feature.connectedNodeId
                                        }
                                    } else Modifier
                                ),
                            shape = RoundedCornerShape(8.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF131B26))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = feature.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White
                                    )
                                    val detail = buildString {
                                        append(feature.type.name)
                                        feature.side?.let { append(" • ${it.name}") }
                                        feature.roomSize?.let { append(" • ${it.widthMeters.toInt()}×${it.depthMeters.toInt()}m") }
                                        feature.connectedFloorId?.let {
                                            val label = resolveFloorLabel(it, sortedFloors)
                                            append(" • Links to $label")
                                        }
                                    }
                                    Text(
                                        text = detail,
                                        fontSize = 11.sp,
                                        color = Color(0xFF90A4AE)
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isVertical) {
                                        Text(
                                            text = "Link",
                                            fontSize = 11.sp,
                                            color = Color(0xFF4FC3F7),
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.clickable {
                                                editingConnectorNode = feature
                                                connectorFloorInput = feature.connectedFloorId.orEmpty()
                                                connectorNodeIdInput = feature.connectedNodeId
                                            }
                                        )
                                    }
                                    Text(
                                        text = "Edit",
                                        fontSize = 11.sp,
                                        color = Color(0xFF81D4FA),
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable {
                                            editingFeatureNode = feature
                                            editFeatureName = feature.name
                                            editFeatureSide = feature.side
                                            editFeatureRoomSize = feature.roomSize ?: RoomSize.MEDIUM
                                        }
                                    )
                                    Text(
                                        text = "Del",
                                        fontSize = 11.sp,
                                        color = Color(0xFFEF5350),
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable {
                                            deletingFeatureNode = feature
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Corridor Segments",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFB0BEC5)
                    )
                }

                itemsIndexed(activeMap.segments) { _, segment ->
                    val start = nodeMap[segment.startNodeId]
                    val end = nodeMap[segment.endNodeId]

                    val startLabel = start?.label?.ifBlank { "Node ${start.id}" } ?: "Start"
                    val endLabel = end?.label?.ifBlank {
                        when (end.type) {
                            NodeType.TURN_LEFT -> "Left Turn"
                            NodeType.TURN_RIGHT -> "Right Turn"
                            NodeType.END -> "Exit"
                            else -> "Node ${end.id}"
                        }
                    } ?: "End"

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF131822))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$startLabel → $endLabel",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White
                            )
                            Text(
                                text = String.format("%.1f m", segment.distanceMeters),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF4FC3F7)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        val updated = activeMap.copy(
                            name = mapName.ifBlank { "Indoor Map" },
                            buildingId = buildingId.trim().ifBlank { IndoorMap.DEFAULT_BUILDING_ID },
                            floorId = "floor-$floorNumber",
                            floorLabel = floorLabel.trim().ifBlank { defaultLabelForFloor(floorNumber) },
                            floorNumber = floorNumber
                        )
                        val conflict = findConflictingFloorMap(allSavedMaps, updated)
                        if (conflict != null) {
                            pendingSaveCandidate = updated
                            conflictingFloorMap = conflict
                        } else {
                            activeMap = updated
                            onSaveMap(updated)
                            isSaved = true
                        }
                    },
                    enabled = !isSaved,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00E5FF),
                        contentColor = Color.Black
                    )
                ) {
                    Text(
                        text = if (isSaved) "SAVED ✓" else "SAVE MAP",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = onDiscard,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF263238),
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = "DONE",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }

    // Duplicate (buildingId, floorId) conflict dialog
    val conflict = conflictingFloorMap
    val candidate = pendingSaveCandidate
    if (conflict != null && candidate != null) {
        AlertDialog(
            onDismissRequest = {
                conflictingFloorMap = null
                pendingSaveCandidate = null
            },
            title = { Text("Floor Already Exists") },
            text = {
                Text(
                    "\"${conflict.name}\" is already saved as ${candidate.floorLabel} " +
                        "(${candidate.floorId}) in ${candidate.buildingId}. Replace it?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        activeMap = candidate
                        onReplaceFloorMap(conflict.id, candidate)
                        isSaved = true
                        conflictingFloorMap = null
                        pendingSaveCandidate = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF5350))
                ) {
                    Text("Replace")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    conflictingFloorMap = null
                    pendingSaveCandidate = null
                }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Dialog to link a Stair or Elevator to another floor (and optional matching connector node)
    editingConnectorNode?.let { connector ->
        val otherFloors = sortedFloors.filter { it.id != activeMap.id }
        val selectedTargetFloor = otherFloors.firstOrNull { it.floorId == connectorFloorInput.trim() }
        val matchingTargetNodes = selectedTargetFloor?.buildingNodes?.filter {
            it.type == connector.type
        }.orEmpty()

        AlertDialog(
            onDismissRequest = { editingConnectorNode = null },
            title = { Text("Link ${connector.name} to Floor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = connectorFloorInput,
                        onValueChange = {
                            connectorFloorInput = it
                            connectorNodeIdInput = null
                        },
                        label = { Text("Target Floor ID (e.g. floor-2)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (otherFloors.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            otherFloors.take(4).forEach { target ->
                                val isChosen = connectorFloorInput == target.floorId
                                if (isChosen) {
                                    Button(
                                        onClick = {
                                            connectorFloorInput = target.floorId
                                            connectorNodeIdInput = null
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("F${target.floorNumber}", fontSize = 11.sp)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            connectorFloorInput = target.floorId
                                            connectorNodeIdInput = null
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("F${target.floorNumber}", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (matchingTargetNodes.isNotEmpty()) {
                        Text(
                            text = "Target ${connector.type.name.lowercase()} node:",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        matchingTargetNodes.forEach { targetNode ->
                            val isPicked = connectorNodeIdInput == targetNode.id
                            if (isPicked) {
                                Button(
                                    onClick = { connectorNodeIdInput = targetNode.id },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(targetNode.name)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { connectorNodeIdInput = targetNode.id },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(targetNode.name)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val oldFloorId = connector.connectedFloorId
                    val oldNodeId = connector.connectedNodeId
                    val cleanFloorId = connectorFloorInput.trim().ifBlank { null }
                    val cleanNodeId = if (cleanFloorId != null) connectorNodeIdInput else null
                    val updatedNodes = activeMap.buildingNodes.map {
                        if (it.id == connector.id) {
                            it.copy(
                                connectedFloorId = cleanFloorId,
                                connectedNodeId = cleanNodeId
                            )
                        } else it
                    }
                    val updatedEdges = buildUnifiedNavigationEdges(
                        nodes = activeMap.nodes,
                        segments = activeMap.segments,
                        buildingNodes = updatedNodes,
                        existingEdges = activeMap.navigationEdges.filterNot {
                            ((it.fromNodeId == connector.id && it.toNodeId != cleanNodeId) ||
                                (it.toNodeId == connector.id && it.fromNodeId != cleanNodeId)) &&
                                it.distanceMeters == 0f
                        }
                    )
                    activeMap = activeMap.copy(
                        buildingNodes = updatedNodes,
                        navigationEdges = updatedEdges
                    )
                    // Clear old reverse link if connection was removed or redirected
                    if ((oldFloorId != null || oldNodeId != null) &&
                        (oldFloorId != cleanFloorId || oldNodeId != cleanNodeId)
                    ) {
                        onUnlinkConnectorBidirectional(
                            activeMap.buildingId,
                            oldFloorId,
                            connector.id,
                            "floor-$floorNumber",
                            oldNodeId
                        )
                    }
                    // Bidirectionally link the selected matching node on the target floor map
                    if (selectedTargetFloor != null && cleanNodeId != null) {
                        onLinkConnectorBidirectional(
                            selectedTargetFloor,
                            cleanNodeId,
                            "floor-$floorNumber",
                            connector.id
                        )
                    }
                    isSaved = false
                    editingConnectorNode = null
                }) {
                    Text("UPDATE")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingConnectorNode = null }) {
                    Text("CANCEL")
                }
            }
        )
    }

    // Dialog to edit a placed BuildingNode (Room, Door, Junction, POI, Stairs, Elevator, Entrance, Exit)
    editingFeatureNode?.let { feature ->
        val isRoom = feature.type == SemanticNodeType.ROOM
        AlertDialog(
            onDismissRequest = { editingFeatureNode = null },
            title = { Text("Edit ${feature.type.name.lowercase().replaceFirstChar { it.uppercase() }}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editFeatureName,
                        onValueChange = { editFeatureName = it },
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
                                val selected = editFeatureSide == side
                                if (selected) {
                                    Button(onClick = { editFeatureSide = side }, modifier = Modifier.weight(1f)) {
                                        Text(side.name)
                                    }
                                } else {
                                    OutlinedButton(onClick = { editFeatureSide = side }, modifier = Modifier.weight(1f)) {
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
                                val selected = editFeatureRoomSize == size
                                val label = "${size.widthMeters.toInt()}×${size.depthMeters.toInt()}m"
                                if (selected) {
                                    Button(onClick = { editFeatureRoomSize = size }, modifier = Modifier.weight(1f)) {
                                        Text(label, fontSize = 11.sp)
                                    }
                                } else {
                                    OutlinedButton(onClick = { editFeatureRoomSize = size }, modifier = Modifier.weight(1f)) {
                                        Text(label, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = editFeatureName.isNotBlank(),
                    onClick = {
                        val updatedFeature = feature.copy(
                            name = editFeatureName.trim(),
                            side = if (isRoom) editFeatureSide ?: feature.side else feature.side,
                            roomSize = if (isRoom) editFeatureRoomSize else feature.roomSize
                        )
                        val updatedNodes = activeMap.buildingNodes.map { node ->
                            when {
                                node.id == feature.id -> updatedFeature
                                isRoom && node.type == SemanticNodeType.DOOR && node.connectedNodeId == feature.id -> {
                                    val geom = computeRoomGeometry(updatedFeature, IndoorMap.DEFAULT_CORRIDOR_WIDTH_METERS)
                                    node.copy(
                                        name = "${updatedFeature.name} Door",
                                        x = geom.doorPoint.x,
                                        z = geom.doorPoint.z,
                                        side = updatedFeature.side
                                    )
                                }
                                else -> node
                            }
                        }
                        val updatedEdges = buildUnifiedNavigationEdges(
                            nodes = activeMap.nodes,
                            segments = activeMap.segments,
                            buildingNodes = updatedNodes,
                            existingEdges = emptyList()
                        )
                        activeMap = activeMap.copy(
                            buildingNodes = updatedNodes,
                            navigationEdges = updatedEdges
                        )
                        if (selectedNode?.id == feature.id) {
                            selectedNode = updatedFeature
                        }
                        isSaved = false
                        editingFeatureNode = null
                    }
                ) {
                    Text("UPDATE")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingFeatureNode = null }) {
                    Text("CANCEL")
                }
            }
        )
    }

    // Dialog to confirm deleting a BuildingNode
    deletingFeatureNode?.let { feature ->
        AlertDialog(
            onDismissRequest = { deletingFeatureNode = null },
            title = { Text("Delete ${feature.name}?") },
            text = {
                Text(
                    if (feature.type == SemanticNodeType.ROOM) {
                        "This removes the room, its connected door, and associated navigation links. Remember to tap Save Map to persist changes."
                    } else {
                        "This removes \"${feature.name}\" and its navigation links. Remember to tap Save Map to persist changes."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val isVertical = feature.type == SemanticNodeType.STAIRS || feature.type == SemanticNodeType.ELEVATOR
                        if (isVertical && (feature.connectedFloorId != null || feature.connectedNodeId != null)) {
                            onUnlinkConnectorBidirectional(
                                activeMap.buildingId,
                                feature.connectedFloorId,
                                feature.id,
                                activeMap.floorId,
                                feature.connectedNodeId
                            )
                        }
                        val idsToRemove = mutableSetOf(feature.id)
                        if (feature.type == SemanticNodeType.ROOM) {
                            activeMap.buildingNodes
                                .filter { it.type == SemanticNodeType.DOOR && it.connectedNodeId == feature.id }
                                .forEach { idsToRemove.add(it.id) }
                        }
                        val remainingNodes = activeMap.buildingNodes.filterNot { it.id in idsToRemove }
                        val updatedEdges = buildUnifiedNavigationEdges(
                            nodes = activeMap.nodes,
                            segments = activeMap.segments,
                            buildingNodes = remainingNodes,
                            existingEdges = activeMap.navigationEdges.filterNot {
                                it.fromNodeId in idsToRemove || it.toNodeId in idsToRemove
                            }
                        )
                        activeMap = activeMap.copy(
                            buildingNodes = remainingNodes,
                            navigationEdges = updatedEdges
                        )
                        if (selectedNode?.id in idsToRemove) {
                            selectedNode = null
                        }
                        isSaved = false
                        deletingFeatureNode = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF5350))
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingFeatureNode = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun defaultLabelForFloor(floorNumber: Int): String = when {
    floorNumber == 0 -> "Ground Floor"
    floorNumber < 0 -> "Basement ${-floorNumber}"
    else -> "Floor $floorNumber"
}

@Composable
private fun MetricItem(label: String, value: String, valueColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, fontSize = 11.sp, color = Color(0xFF90A4AE))
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}
