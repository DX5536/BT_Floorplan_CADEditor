# Architecture

> Guiding rule (ponytail): the simplest thing that works. Add a module, library or abstraction only when a second real use case shows up.

## 1. Stack

| Concern | Choice | Why |
|---------|--------|-----|
| Language | Kotlin 2.x | |
| UI | Jetpack Compose + Material 3 | Custom `Canvas` for the drawing, M3 for chrome |
| Async | Coroutines + Flow | BLE notifications → `SharedFlow` |
| DI | Manual constructor injection (`AppContainer`) | Small graph. Hilt only if it grows. |
| Persistence | Plain files in app storage: `projects/<hash>.btcad` (session, `ProjectCodec`), a private copy of the DXF, `readings.log` (N-06) | Room was planned; one text file per plan was enough so far (DECISIONS 12-12) |
| File access | Storage Access Framework (`OpenDocument`, `CreateDocument`) | No storage permission |
| BLE | Android `BluetoothLeScanner` / `BluetoothGatt` behind our own `LaserDevice` interface | Thin wrapper. No third-party BLE lib unless reliability demands it. |
| DXF | **Own parser/writer** in pure Kotlin (`:core:dxf`) | No maintained, permissively licensed Kotlin/Java DXF lib that supports patch-writing. The DXF tag format is simple. |
| Geometry / solver | Pure Kotlin (`:core:geometry`). Least squares via small dense normal equations (Cholesky). | Networks are < 2k unknowns. No external linear-algebra lib. |
| Tests | JUnit 5 + Kotest assertions. Compose UI tests. Turbine for Flows. | |
| Build | Gradle KTS, version catalog, convention plugins only when duplication hurts | |

minSdk 26 · targetSdk latest · single-activity · edge-to-edge.

## 2. Modules

As built (2026-12-12). Split further only when a module gets in the way; see [DECISIONS.md](DECISIONS.md).

```
:app             Activity, AppContainer (manual DI), theme, plan canvas/screen/ViewModel, BLE client, device screen, export
:core:geometry   Vec2 (Double), Segment, Polygon (shoelace, fan area from measured lengths), AxisLock, SnapEngine   [pure JVM]
:core:dxf        DxfReader (tokenizer → entities, blocks, encodings), DimensionDetector, DxfPatchWriter             [pure JVM]
:core:measure    Slots/readings model, MeasurementSession, ManualInput, Format, device protocol (LaserDevice,
                 FrameAssembler, GenericAsciiParser, BleProfiles, AaFrame), FakeLaserDevice                        [pure JVM]
```

The pure-JVM modules hold most of the logic and are unit-tested (`./gradlew check`). They run on the dev machine without an emulator. The least-squares solver and the PDF report are not built yet; see ROADMAP.

## 3. Data model (`:core:model`)

```kotlin
data class Project(id, name, sourceUri, sourceHash, createdAt, settings: ProjectSettings)

data class PointRef(            // a stable reference into the DXF
    val entityHandle: String?,  // null for free / user points
    val vertexIndex: Int?,      // or a SnapKind (MID, CENTER, INTERSECTION…)
    val kind: SnapKind,
    val xy: Vec2                // resolved world coords (UTM, Double)
)

enum class SlotKind { DISTANCE, POLYGON, ANGLE, HEIGHT, WALL_THICKNESS, OPENING, OTHER }
enum class AxisLock { FREE, HORIZONTAL, VERTICAL, PARALLEL, PERPENDICULAR }

data class MeasurementSlot(
    id, projectId, kind, points: List<PointRef>, axisLock,
    drawnValue: Double,          // from geometry
    annotatedValue: Double?,     // from DXF text, if detected
    origin: SlotOrigin,          // DXF_NATIVE_DIM, DXF_EXPLODED_DIM, USER, AUTO_CONNECT
    sourceHandles: List<String>, label: String?, note: String?, queueOrder: Int?
)

enum class ReadingSource { LASER, TAPE, MANUAL, COMPUTED, INDIRECT }

data class Reading(
    id, slotId, value: Double, unit = METRE, source: ReadingSource,
    sigma: Double,               // a-priori std-dev for the solver
    deviceId: String?, rawFrameHex: String?, tiltDeg: Double?,
    takenAt: Instant, photoUri: String?, accepted: Boolean
)
```

A slot can have several readings. The *effective value* comes from the conflict policy (F-23).

## 4. Key flows

### 4.1 Reading arrives
```
BLE notify → FrameParser (bytes → Reading?) → ReadingRepository.persistRaw()  (N-06, always first)
          → ActiveSlotController.assign(reading)  → Haptics/Audio → UI state
          → GuidedQueue.advance()  (if enabled)
```
No active slot? The reading goes to an **inbox** the user can drag onto a slot later. A reading is never dropped.

### 4.2 Two-point selection with a snapping preview (F-05/F-06)
```
pointerDown → SnapEngine.query(screen→world, radiusPx) → first PointRef
pointerMove → candidates = snapPoints ∪ axisLockProjections(first, nearbyEdges)
            → best by (screen distance, priority: endpoint > intersection > mid > axis > free)
            → PreviewState(line, lockGlyph, lengthLabel, loupe)
pointerUp   → create slot → becomes active slot
```
The SnapEngine uses a spatial grid index (uniform grid, built at load) over world-space segments. Snap radius is defined in **dp**, converted through the current zoom.

### 4.3 Rendering (N-01, N-02)
- At load: convert entities to `RenderBatch`es per layer: float arrays **relative to `localOrigin = extents.min`**.
- Draw with `drawPoints/drawLines` on a Compose `Canvas` via `drawIntoCanvas` (`Canvas.drawLines(FloatArray)`), and the view matrix on the canvas.
- Texts are cached `TextLayoutResult`s, culled by bbox and minimum screen size.
- The overlay (selection, preview, slots, Δ badges) is drawn in a separate layer that redraws on every pointer move. The base layer is cached as a `Picture` / `GraphicsLayer` until the zoom bucket changes.

### 4.4 Geometry refinement (F-20/F-21)
- Unknowns: 2D positions of the vertices referenced by slots, plus anything coupled through rigid entities (same polyline). Fixed: user-pinned points (at least 2 or 1 + bearing).
- Observations: distances (all sources with sigma), angles, axis locks as soft constraints.
- Gauss–Newton with Cholesky. Report residuals, standardised residuals, and blunders > 3σ.
- Output: displaced vertices → preview overlay → user accepts → writer emits a corrected copy.

## 5. Bluetooth layer (`:device`)

```kotlin
interface LaserDevice {
    val state: StateFlow<ConnectionState>      // Disconnected, Scanning, Connecting, Ready(battery), Error
    val readings: SharedFlow<DeviceReading>    // distance/tape/angle + raw bytes
    suspend fun connect(address: String)
    suspend fun trigger()                      // if the device supports a remote shot
    suspend fun disconnect()
}
```
Protocol specifics live in `FrameParser` implementations, one per device family, selected by advertised name/UUID. See [BLE_PROTOCOL.md](BLE_PROTOCOL.md). Auto-reconnect runs with exponential backoff while the plan screen is visible. A foreground service is used only during an active measuring session.

## 6. Error handling and safety

- Unsupported DXF entities are counted and listed, not fatal.
- Parser failure shows the line number and group code; the file is never modified.
- All writes go to new files. Room migrations are tested.

## 7. Testing strategy

| Layer | Tests |
|-------|-------|
| `:core:geometry` | Property tests: snapping, shoelace area, solver convergence on synthetic networks with noise |
| `:core:dxf` | Fixtures (DXF_SPEC §6), dimension pairing precision/recall, round-trip equality |
| `:device` | FrameParser with captured hex frames, plus fake device flows (Turbine) |
| `:feature:*` | ViewModel tests, Compose UI tests for selection/keypad, screenshot tests for the themes |
| Manual | On-site checklist in [ROADMAP.md](ROADMAP.md) per milestone |
