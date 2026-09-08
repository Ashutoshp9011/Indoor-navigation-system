# ARCore Indoor Navigation Map

A native Android mobile application built with **Kotlin**, **Jetpack Compose**, and **Google ARCore** that creates a 2D indoor floor-plan navigation map by tracking user walking movement **exclusively using ARCore 6DoF Camera Pose**.

---

## 1. Core Principle & Architecture

### Strictly No External Positioning or Pedometers
The application **does not use**:
- ❌ GPS or Google Maps (no outdoor positioning)
- ❌ Accelerometer or Gyroscope raw IMU double integration (which suffers from exponential drift)
- ❌ Step detector / pedometer sensor (which relies on arbitrary stride length estimates)
- ❌ External positioning hardware, BLE beacons, or Wi-Fi triangulation

### Primary & Sole Source: ARCore 6DoF Camera Tracking
The app relies solely on ARCore’s Visual-Inertial Odometry (VIO), extracting:
$$\text{Frame} \longrightarrow \text{Camera} \longrightarrow \text{Pose} \longrightarrow \text{Translation } (X, Y, Z) \ \& \ \text{Orientation } (q_x, q_y, q_z, q_w)$$

---

## 2. Core Mathematical Algorithm

### A. Horizontal Floor-Plane Movement (Discarding $\Delta Y$)
To ensure lifting or lowering the phone does not falsely add walking distance:
$$\Delta X = X_{\text{current}} - X_{\text{previous}}$$
$$\Delta Z = Z_{\text{current}} - Z_{\text{previous}}$$
$$\Delta Y = 0 \quad (\text{strictly ignored})$$

The horizontal displacement vector on the floor plane is:
$$\mathbf{m} = (\Delta X, \Delta Z)$$

### B. Horizontal Camera Forward Direction
In ARCore camera space, the optical axis points along $-Z$: $\mathbf{v}_{\text{cam}} = (0, 0, -1)$.
Transforming by the camera rotation quaternion $(q_x, q_y, q_z, q_w)$:
$$v_x = -2(q_x q_z + q_w q_y)$$
$$v_z = -(1 - 2(q_x^2 + q_y^2))$$
Projecting onto the horizontal plane and normalizing:
$$\mathbf{u}_{\text{heading}} = \frac{(v_x, v_z)}{\sqrt{v_x^2 + v_z^2}}$$

### C. Signed Movement Projection
At the start of each straight corridor segment, the active horizontal unit direction vector $\mathbf{d}_{\text{active}}$ is locked.
For each subsequent camera pose update, the movement is projected using a dot product:
$$\text{signedMovement} = \mathbf{m} \cdot \mathbf{d}_{\text{active}} = \Delta X \cdot d_x + \Delta Z \cdot d_z$$

- **Walking forward**: $\text{signedMovement} > 0 \implies$ distance accumulates positively.
- **Walking backward**: $\text{signedMovement} < 0 \implies$ signed displacement.
- **Moving phone vertically (up/down)**: $\mathbf{m} = (0, 0) \implies \text{distance} = 0$.
- **Moving phone sideways (strafing)**: $\mathbf{m} \perp \mathbf{d}_{\text{active}} \implies \mathbf{m} \cdot \mathbf{d}_{\text{active}} = 0$.
- **Rotating phone in place**: $\Delta X = 0, \Delta Z = 0 \implies \text{distance} = 0$.

### D. Deadband Noise Filtering
To eliminate micro-jitter and resting hand tremors:
$$\text{if } |\text{signedMovement}| < \text{POSITION\_NOISE\_THRESHOLD\_METERS} \ (0.01\text{m}), \text{ ignore update.}$$
All tracking parameters are centralized in `TrackingConfig`:
```kotlin
data class TrackingConfig(
    val positionNoiseThresholdMeters: Float = 0.01f, // 1cm noise deadband
    val minSegmentDistanceMeters: Float = 0.10f,     // Min segment distance
    val maxSingleFrameJumpMeters: Float = 1.20f,     // Rejects relocalization teleport jumps
    val minTimeBetweenUpdatesMs: Long = 16L
)
```

### E. Explicit Turn Handling & 2D Map Change of Basis
When the user reaches a corner and presses `← LEFT` or `RIGHT →`:
1. The active walking segment is finalized with its accumulated distance.
2. A turn node (`NodeType.TURN_LEFT` or `NodeType.TURN_RIGHT`) is placed at the user's current 2D coordinates.
3. The new horizontal walking direction $\mathbf{d}_{\text{active}}$ is acquired from the camera's heading at that exact instant.
4. Using linear change of basis relative to the origin heading $\mathbf{u}_{\text{init}} = (u_{0x}, u_{0z})$, the 2D map unit direction vector is:
   $$\mathbf{u}_{\text{map}} = \begin{pmatrix} -d_x u_{0z} + d_z u_{0x} \\ d_x u_{0x} + d_z u_{0z} \end{pmatrix}$$
   This maps forward to $(0, 1)$, a $90^\circ$ right turn to $(1, 0)$, and a $90^\circ$ left turn to $(-1, 0)$ without angular ambiguity.
5. The segment distance counter resets to $0.00\text{ m}$. Physical walking is required to accumulate distance on the new segment.

---

## 3. Data Model & Coordinate System

### Local Coordinate System
- Origin $(0, 0)$ is established at the camera's location when **START** is pressed.
- Distances and coordinates are measured in **meters**.

```kotlin
data class MapNode(
    val id: Int,
    val x: Float,
    val z: Float,
    val type: NodeType,
    val label: String = ""
)

enum class NodeType {
    START,
    TURN_LEFT,
    TURN_RIGHT,
    TURN,
    END
}

data class PathSegment(
    val id: Int,
    val startNodeId: Int,
    val endNodeId: Int,
    val distanceMeters: Float,
    val directionRadians: Float
)

data class IndoorMap(
    val id: String,
    val name: String,
    val createdAt: Long,
    val nodes: List<MapNode>,
    val segments: List<PathSegment>,
    val totalDistanceMeters: Float,
    val directDistanceMeters: Float
)
```

---

## 4. Application Screens & User Flow

1. **Home Screen**:
   - Clean Material 3 landing screen with feature highlights.
   - **NEW MAP**: Launches mapping flow.
   - **SAVED MAPS**: Opens list of stored maps.

2. **Mapping Screen**:
   - **Primary View**: Fullscreen live AR camera feed rendered via OpenGL ES 2.0.
   - **Status HUD**: Displays tracking state (`TRACKING`, `PAUSED`, `INITIALIZING`).
   - **Pause Alert**: Prominently warns: *"Tracking paused. Move the phone slowly so ARCore can understand the environment."* (Safely resumes without sudden distance spikes).
   - **Distance HUD**: Displays **Current Segment Distance**, **Total Path Distance**, and **Direct Line Distance**.
   - **2D Floor Plan Overlay**: Picture-in-picture top-down map showing entrance, segments, turns, segment distance labels, and current user position with directional heading arrow. Includes an expand/collapse toggle.
   - **Controls**: `START`, `← LEFT`, `RIGHT →`, and `FINISH`.

3. **Map Result Screen**:
   - Displays completed top-down 2D vector map.
   - Summarizes total path distance vs straight-line direct distance.
   - Lists segment-by-segment breakdown (e.g. *Entrance → Right Turn: 12.4 m*).
   - Map name input and **SAVE MAP** button.

4. **Saved Maps Screen**:
   - List of locally saved maps with dates, distances, and turn counts.
   - Supports **View/Reopen**, **Rename**, and **Delete**.

---

## 5. Local Persistence

- Maps are persisted offline in app-private storage (`filesDir/saved_maps/<id>.json`).
- Zero cloud or internet connectivity required.
- JSON structure includes map ID, name, timestamp, nodes, segments, distances, and directions.

---

## 6. Important Technical Limitations

> [!WARNING]
> **ARCore Tracking Limitations**
> ARCore visual-inertial tracking is designed for augmented reality experiences, not survey-grade geodetic measurement.
>
> **Factors that affect tracking quality**:
> 1. **Featureless surfaces**: Plain white walls, long featureless corridors, or glass partitions lack visual feature points for optical flow tracking.
> 2. **Low light or glare**: Dim lighting or direct light glare impairs feature detection.
> 3. **Rapid movement**: Fast swings or sudden camera covering will trigger `PAUSED`.
> 4. **Long-session drift**: Visual-inertial odometry accumulates small uncorrected drift over hundreds of meters without visual loop closure.

The UI displays real-time tracking health and pauses distance accumulation during tracking degradation.

---

## 7. Project Structure

```
app/src/main/
├── AndroidManifest.xml
└── java/com/indoornav/
    ├── data/
    │   ├── IndoorMapModels.kt      // MapNode, PathSegment, IndoorMap + JSON
    │   ├── Pose.kt                 // 6DoF Pose model + horizontalForward()
    │   ├── TrackingConfig.kt       // Configurable noise & jump thresholds
    │   ├── Vector2D.kt             // 2D horizontal vector math utilities
    │   └── repository/
    │       └── MapRepository.kt    // Offline JSON map storage
    ├── mapping/
    │   ├── IndoorMapEngine.kt      // Core tracking & mapping engine
    │   └── MapPoint.kt             // 2D point adapter
    ├── tracking/
    │   ├── ARCoreSessionManager.kt // ARCore session lifecycle & 6DoF extraction
    │   ├── BackgroundRenderer.kt   // OpenGL ES 2.0 camera quad renderer
    │   ├── CameraGLSurfaceView.kt  // GL surface view driving per-frame ticks
    │   └── PoseTracker.kt          // Bridge between ARCore & IndoorMapEngine
    └── ui/
        ├── HomeScreen.kt           // Landing screen
        ├── MainActivity.kt         // Navigation & activity lifecycle
        ├── MappingScreen.kt        // AR camera screen with overlay
        ├── MapResultScreen.kt      // Finished map review & saving
        ├── Realtime2DMapView.kt    // Top-down 2D floor plan Canvas renderer
        └── SavedMapsScreen.kt      // Saved maps list, rename & delete
```

---

## 8. Building and Testing

### Prerequisites
- Android Studio Ladybug / Meerkat or newer
- JDK 17 or JDK 21
- Physical ARCore-compatible Android phone (running Android 8.0 / API 24+)

### Build Steps
1. Open the project in Android Studio.
2. Run automated unit tests:
   ```powershell
   .\gradlew.bat testDebugUnitTest
   ```
3. Assemble the debug APK:
   ```powershell
   .\gradlew.bat assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`

4. Install onto connected physical device:
   ```powershell
   .\gradlew.bat installDebug
   ```
