package com.indoornav.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.indoornav.data.IndoorMap
import com.indoornav.tracking.CameraGLSurfaceView
import com.indoornav.tracking.PoseTracker
import com.indoornav.tracking.TrackingStatus
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.indoornav.data.CorridorSide
import androidx.compose.material3.OutlinedTextField
import com.indoornav.data.SemanticNodeType
import com.indoornav.data.RoomSize

@Composable
fun MappingScreen(
    poseTracker: PoseTracker,
    onBackClick: () -> Unit,
    onFinishMapping: (IndoorMap) -> Unit
) {
    val state by poseTracker.state.collectAsState()
    val activity = LocalContext.current as Activity

    var isMapExpanded by remember { mutableStateOf(false) }
    var showAddNodeDialog by remember { mutableStateOf(false) }
    var selectedSide by remember { mutableStateOf<CorridorSide?>(null) }
    var showTypeDialog by remember { mutableStateOf(false) }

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

                // Tracking Status Badge
                TrackingStatusBadge(
                    status = state.trackingStatus,
                    message = state.statusMessage
                )
            }

            // Tracking Paused Banner (Requirement 11)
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
                    modifier = Modifier.padding(16.dp),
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
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Text(
                                text = String.format("Total: %.2f m", state.totalPathDistance),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFB0BEC5)
                            )
                            Text(
                                text = "•",
                                color = Color.Gray,
                                fontSize = 14.sp
                            )
                            Text(
                                text = String.format("Direct: %.2f m", state.directDistance),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFB0BEC5)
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
                        .padding(24.dp)
                } else {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 140.dp)
                        .size(width = 170.dp, height = 210.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(2.dp, Color(0xFF00E5FF).copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                }
            ) {
                Realtime2DMapView(
                    nodes = state.nodes,
                    segments = state.segments,
                    currentPosition = state.currentPosition,
                    currentHeading = state.currentHeading,
                    isMapping = state.isMapping,
                    modifier = Modifier.fillMaxSize()
                )

                // Expand / Collapse overlay button
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        .clickable { isMapExpanded = !isMapExpanded }
                        .padding(6.dp)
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
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                    )
                }
            }
        }


        if (showAddNodeDialog) {
            AlertDialog(
                onDismissRequest = {
                    showAddNodeDialog = false
                    selectedSide = null
                },
                title = {
                    Text("Select Corridor Side")
                },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Where is the node located relative to the corridor?")

                        Button(
                            onClick = {
                                selectedSide = CorridorSide.LEFT
                                showAddNodeDialog = false
                                showTypeDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("LEFT SIDE")
                        }

                        Button(
                            onClick = {
                                selectedSide = CorridorSide.RIGHT
                                showAddNodeDialog = false
                                showTypeDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("RIGHT SIDE")
                        }
                    }
                },

                confirmButton = {},
                dismissButton = {
                    TextButton(
                        onClick = {
                            showAddNodeDialog = false
                            selectedSide = null
                        }
                    ) {
                        Text("CANCEL")
                    }
                }
            )
        }



        // 4. Bottom Controls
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
                            // If pose wasn't ready yet, start session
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
                // Active Mapping Controls: [ ← LEFT ] [ RIGHT → ] and [ FINISH ]
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {

                    Button(
                        onClick = {
                            selectedSide = null
                            showAddNodeDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF26A69A),
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "+ ADD NODE",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Turn Buttons Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Button(
                            onClick = { poseTracker.turnLeft() },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF1E293B),
                                contentColor = Color(0xFFFFD54F)
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                1.5.dp,
                                Brush.linearGradient(listOf(Color(0xFFFFD54F), Color(0xFFFFB300)))
                            )
                        ) {
                            Text(
                                text = "← LEFT",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Button(
                            onClick = { poseTracker.turnRight() },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF1E293B),
                                contentColor = Color(0xFFFFD54F)
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                1.5.dp,
                                Brush.linearGradient(listOf(Color(0xFFFFB300), Color(0xFFFFD54F)))
                            )
                        ) {
                            Text(
                                text = "RIGHT →",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // FINISH Button
                    Button(
                        onClick = {
                            val map = poseTracker.finishMapping()
                            if (map != null) {
                                onFinishMapping(map)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFEF5350),
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "FINISH",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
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
