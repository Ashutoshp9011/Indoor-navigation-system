package com.indoornav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.indoornav.data.IndoorMap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SavedMapsScreen(
    maps: List<IndoorMap>,
    onBackClick: () -> Unit,
    onViewMap: (IndoorMap) -> Unit,
    onRenameMap: (String, String) -> Unit,
    onDeleteMap: (String) -> Unit
) {
    var mapToRename by remember { mutableStateOf<IndoorMap?>(null) }
    var renameText by remember { mutableStateOf("") }
    var mapToDelete by remember { mutableStateOf<IndoorMap?>(null) }
    var selectedBuildingFilter by remember { mutableStateOf<String?>(null) }

    val buildings = remember(maps) {
        maps.map { it.buildingId }.distinct().sorted()
    }
    val filteredMaps = remember(maps, selectedBuildingFilter) {
        val list = if (selectedBuildingFilter == null) maps else maps.filter { it.buildingId == selectedBuildingFilter }
        list.sortedWith(compareBy<IndoorMap> { it.buildingId }.thenBy { it.floorNumber }.thenByDescending { it.createdAt })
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
            // Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Color(0xFF1E293B), CircleShape)
                        .clickable { onBackClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "←", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.width(16.dp))

                Text(
                    text = "Saved Indoor Maps",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            // Building filter chips when multiple buildings exist
            if (buildings.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        label = "All Buildings",
                        selected = selectedBuildingFilter == null,
                        onClick = { selectedBuildingFilter = null }
                    )
                    buildings.forEach { building ->
                        FilterChip(
                            label = building,
                            selected = selectedBuildingFilter == building,
                            onClick = { selectedBuildingFilter = building }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (filteredMaps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "No saved maps yet",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF90A4AE)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Start a new mapping session to create and save indoor navigation floor plans.",
                            fontSize = 13.sp,
                            color = Color.Gray,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredMaps, key = { it.id }) { map ->
                        SavedMapCard(
                            map = map,
                            onView = { onViewMap(map) },
                            onRename = {
                                renameText = map.name
                                mapToRename = map
                            },
                            onDelete = { mapToDelete = map }
                        )
                    }
                }
            }
        }
    }

    // Rename Dialog
    mapToRename?.let { targetMap ->
        AlertDialog(
            onDismissRequest = { mapToRename = null },
            title = { Text("Rename Map") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Map Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = renameText.isNotBlank(),
                    onClick = {
                        onRenameMap(targetMap.id, renameText.trim())
                        mapToRename = null
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { mapToRename = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Delete Confirmation Dialog
    mapToDelete?.let { targetMap ->
        AlertDialog(
            onDismissRequest = { mapToDelete = null },
            title = { Text("Delete Map") },
            text = { Text("Delete \"${targetMap.name}\"? This action cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteMap(targetMap.id)
                        mapToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF5350))
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { mapToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .background(
                color = if (selected) Color(0xFF00E5FF) else Color(0xFF1E293B),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.Black else Color(0xFFCBD5E1)
        )
    }
}

@Composable
private fun SavedMapCard(
    map: IndoorMap,
    onView: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val dateString = remember(map.createdAt) {
        val formatter = SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault())
        formatter.format(Date(map.createdAt))
    }
    val summary = remember(map) { map.summaryCounts() }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onView() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF141A24))
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = map.name,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "${map.buildingId} • ${map.floorLabel}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF80D8FF)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = dateString,
                        fontSize = 11.sp,
                        color = Color(0xFF90A4AE)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Rename button
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF263238), RoundedCornerShape(8.dp))
                            .clickable { onRename() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(text = "Rename", fontSize = 12.sp, color = Color(0xFF80D8FF))
                    }

                    // Delete button
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF372024), RoundedCornerShape(8.dp))
                            .clickable { onDelete() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(text = "Delete", fontSize = 12.sp, color = Color(0xFFEF5350))
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Metrics row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(text = "Total Path", fontSize = 11.sp, color = Color.Gray)
                    Text(
                        text = String.format("%.1f m", map.totalDistanceMeters),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF00E5FF)
                    )
                }
                Column {
                    Text(text = "Corridors", fontSize = 11.sp, color = Color.Gray)
                    Text(
                        text = "${map.segments.size}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFD54F)
                    )
                }
                Column {
                    Text(text = "Rooms", fontSize = 11.sp, color = Color.Gray)
                    Text(
                        text = "${summary.rooms}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF81D4FA)
                    )
                }
                Column {
                    Text(text = "Junctions", fontSize = 11.sp, color = Color.Gray)
                    Text(
                        text = "${summary.junctions}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFB74D)
                    )
                }
                Column {
                    Text(text = "Stairs/Lift", fontSize = 11.sp, color = Color.Gray)
                    Text(
                        text = "${summary.verticalConnectors}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFA5B4FC)
                    )
                }
                Column {
                    Text(text = "Dead Ends", fontSize = 11.sp, color = Color.Gray)
                    Text(
                        text = "${summary.deadEnds}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFEF5350)
                    )
                }
            }
        }
    }
}
