# Product Requirements — BT Floorplan CAD Editor

> Status: **Draft v0.1** (2026-12-12). Owner: project lead. Every requirement has an ID (`F-xx`), and tests and commits refer to those IDs.

## 1. Problem

Site plans (*Lagepläne*) and floor plans are often drawn from photos, old plans or rough tape measurements. On site, the surveyor needs to:

1. open the existing DXF on a phone,
2. tap what they want to check (an existing dimension, or any two points),
3. shoot it with a Bluetooth laser distance meter (or read it off the built-in tape),
4. have the value attached to exactly that distance, and later
5. let the drawing be corrected to match the real-world numbers, then export a new DXF.

ZHouse (Android, Chinese market) pairs with the same laser device but is a "draw a new room from scratch" app. It can't load **an existing DXF and refine it**. That's our gap.

## 2. Target user and context

- One person on site, often outdoors in bright sunlight, sometimes with gloves. Device in one hand, phone in the other.
- Works offline (gardens and cellars have no signal).
- Knows CAD layer conventions (German layer names like `GEBAEUDE`, `GRENZE`, `BEMASSUNG`), but is not using CAD on the phone.

## 3. Hardware

Combined **laser distance meter + 5 m tape + cross-line laser + dual-axis inclinometer** with Bluetooth (for example ZHENBING A-100, sold as "绘图款" with 80–100 m laser range). The protocol is documented in [BLE_PROTOCOL.md](BLE_PROTOCOL.md), reverse-engineered from ZHouse.

## 4. Functional requirements

### Core (MVP)

| ID | Requirement | Notes |
|----|-------------|-------|
| F-01 | **Open DXF** (ASCII R12–R2018) from storage via the Storage Access Framework. Render all supported entities with layer colours, linetypes and text. | See [DXF_SPEC.md](DXF_SPEC.md). Never modify the source file. |
| F-02 | **Pan / zoom / rotate** with two fingers, double-tap to zoom, "fit to drawing". Layer panel to show/hide/lock layers. | Must handle UTM coordinates (≈ 5.8 × 10⁶ m) without jitter. |
| F-03 | **Detect existing dimensions**: native `DIMENSION` entities *and* "exploded" dimensions (a 2-point line plus a numeric `TEXT` at its midpoint on a dimension layer). Each becomes a selectable *Measurement slot*. | The sample DXFs use exploded dims only (289 lines / 158 texts on `BEMASSUNG`). |
| F-04 | **Select an existing measurement** → it highlights. The next value from the device is stored on that slot. | User request #4 |
| F-05 | **Select two points** (snap to endpoint, vertex, midpoint, centre, intersection, nearest-on-line). Creates a new Measurement slot between them. | User request #4 |
| F-06 | **Snapping preview line**: after the first point, a rubber-band line follows the finger. It snaps to candidate points and to **axis locks** (horizontal, vertical, parallel or perpendicular to a nearby edge, extension of an edge). A loupe shows the area under the finger. | User request #5 |
| F-07 | **Bluetooth laser**: scan, pair, auto-reconnect, show battery and connection state. When a reading arrives it fills the *active* slot, gives haptic and audio feedback, and moves on to the next slot in the queue. | User request #2 |
| F-08 | **Tape readings**: readings sent from the device's tape mode are stored with `source = TAPE`. If the device doesn't transmit tape values, the manual keypad opens prefilled with the tape icon. | User request #8 |
| F-09 | **Manual entry** for anything the device can't measure (wall thickness, reveal depth, post size). Numeric keypad with a German/English decimal separator, unit (m/cm/mm) and simple expressions (`0,24+0,015`). Tags: *wall thickness, opening, height, other*. | User request #9 |
| F-10 | **Surface / polygon**: select ≥ 3 points → closed polygon. Shows area (shoelace formula) and perimeter from drawing geometry. If side lengths are measured, the app asks for the **diagonals** it needs (n−3 for an n-gon) to fix the shape, then computes the *measured* area. | User request #6 |
| F-11 | **Auto-connect** (extra): select N points → generate computed distances as a chain, a closed loop, all pairs, or a minimum spanning tree. They're shown as `source = COMPUTED`, and any of them can be promoted to "to measure". | User request #10 |
| F-12 | **Measurement list**: a filterable list (unmeasured / measured / conflict) with drawing value, measured value, Δ, source, time and note. Tapping a row zooms to the slot on the plan. | |
| F-13 | **Export**: (a) a new DXF (`<name>_measured_<date>.dxf`) with an added layer `MESS_ERGEBNIS` holding true `DIMENSION` entities and colour-coded Δ annotations, the original entities untouched; (b) CSV and PDF measurement report. | ✅ DXF + PDF report + CSV in one Export. The PDF shows a summary, the plan zoomed to what was measured with numbered markers, then tables for distances, areas (measured area, squareness), other values and the inbox, then the photos (2 per page) and a last page "For an AI assistant" with a ready-to-paste brief and the data as semicolon rows |
| F-14 | **Project autosave and undo/redo**. A project = source DXF reference + measurement DB + photos. | ✅ autosave + reopen last plan + "Start over"; photos pending |

### Refinement (v1.x)

| ID | Requirement |
|----|-------------|
| F-20 | **Apply measurement to geometry, simple mode**: choose a fixed end; the other end slides along the line direction to the measured length. Connected vertices follow. |
| F-21 | **Network adjustment, least squares**: treat all measured distances, angles and fixed points as observations with weights (laser σ≈2 mm + 50 ppm, tape σ≈1 mm, manual σ user-set). Solve for vertex positions and show residuals. Flag observations whose residual exceeds 3σ. Own solver in `:core:geometry`; GPL tools (GNU Gama, JAG3D) only to cross-check results ([FEATURE_SCAN](FEATURE_SCAN.md)). |
| F-22 | **Closure check**: for a measured closed polygon, show the misclosure and highlight the worst side. For a 4-sided area with a measured diagonal, also show how far it is out of square in mm (like Leica DISTO Plan's *Diagonal*). ✅ out-of-square + measured area (`AreaCheck`); misclosure for redundant readings still open |
| F-23 | **Conflict detection**: a new reading that differs > tolerance from a previous reading of the same slot asks *replace / average / keep both*. |

### Extras inspired by ZHouse and the hardware

| ID | Feature | Why |
|----|---------|-----|
| F-30 | **Guided measuring queue**: the user picks the slots to verify, and the app walks them in a sensible spatial order. It speaks the next target ("House north wall, 10.58 m") and auto-advances after each reading. | Hands-free with gloves |
| F-31 | **Indirect measurements**: height from two distances (Pythagoras), and horizontal distance from slope distance plus the device's tilt angle. | Device has a dual-axis inclinometer |
| F-32 | **Angle capture** from the device inclinometer onto a `WINKEL` slot. | |
| F-33 | **Photo attachment** to any measurement (camera intent), shown as a pin. | ✅ Camera or gallery (system photo picker, no permission), linked to the selected measurement, markup with pen, ruler with typed length and text; the original stays, markup goes to a copy. Thumbnails in the sheet; a camera pin beside the linked measurement opens the photo (count badge for several) |
| F-34 | **Compass / north overlay** using the phone's magnetometer, compared with the drawing's north arrow (`NORDEN` layer). Supports the *LaBan* (compass) variant of the plan. | |
| F-35 | **Openings quick-add**: tap a wall segment → add a door or window with width, offset from corner and height (manual or laser). | ZHouse room-drawing feature |
| F-36 | **Room mode**: draw a room from scratch with consecutive laser shots (ZHouse-style) and insert it into the DXF on a new layer. | Parity with ZHouse |
| F-37 | **Tolerance presets** (garden ±2 cm, building ±5 mm, interior ±2 mm) drive the colours of the Δ badges. | | Presets: interior ±10 mm, exterior ±50 mm, or a custom value in mm.
| F-38 | **Device-less demo mode**: simulated readings for testing and onboarding. | Testability |
| F-39 | **Keyboard-mode meters**: meters that pair as a Bluetooth keyboard (e.g. Leica X3/X4, some Bosch) type the value and Enter. Such input becomes a reading for the active slot, like a BLE reading. | ✅ `KeyboardWedge`. Seen in Floor Plan Creator ([FEATURE_SCAN](FEATURE_SCAN.md)) |
| F-41 | **Stake-out**: enter a step length; the app shows the next target distance and counts points while the user walks the meter. Seen in ZHouse's two-way meter screen ([ZHOUSE_STUDY](ZHOUSE_STUDY.md) §3). | idea |
| F-40 | **More meter brands**: Leica DISTO (float32) and Bosch GLM C binary formats next to the generic text parser. Unverified on hardware; the Learn view shows raw bytes. | ✅ parsers in place |
| F-42 | **Angle lock**: in 2-Point mode, lock the line's direction from the origin (type the bearing, ° counter-clockwise from +x). The laser distance then places the far end along that ray, for shots that hit a target at a non-90° angle. | ✅ `projectOnRay`, `SlotOrigin.SKETCH` |
| F-43 | **New sketch**: start an empty plan in metres on site (metre dot grid), roughly draw lines and items, refine each with the meter. Rough lines keep their direction; a reading sets their length. Saved as a blank R12 DXF, so export works like any plan. | ✅ `BlankSketch` |
| F-44 | **Exterior items**: a library of ~40 garden and site items (buildings, surfaces, plants, water, play, outdoor living) at typical sizes. Every size is typed or measured in metres; the laser resizes the item around its centre. Move by drag; rename, rotate, duplicate and delete in the editor. Exported on layer `SKIZZE`, in the PDF and in the AI prompt. Study: [FEATURE_SCAN](FEATURE_SCAN.md) §5. | ✅ `OutdoorAssets`, `SketchItem` |
| F-45 | **Scale bar and map tools pill**: a round-length scale bar on the plan and the map tools (fit, add item, photo) in one floating pill. Lucide icons (ISC) that animate on press and stay still when system animations are off. | ✅ |
| F-46 | **Fences and walls**: wooden, metal and wire-mesh fences, gates, walls and garden walls in the item library. Fences have square posts (size typed) at a usual spacing plus per-gap overrides from the start (real plans: posts 6–8 cm, mostly 2,5 m, some 1,63 / 1,89 / 2,44 m). Walls have a thickness. Posts export as squares on `SKIZZE`. | ✅ `postOffsets`. Wall "measured face" (ZHouse) not yet |
| F-47 | **Surface names and colours**: rename an area, pick its fill (or Auto, a stable colour per area). Items get a colour too. Ten presets plus Custom (drag a colour wheel and brightness, or type hex or R, G, B). Tap an area's label or inside it to select it. Shape presets: square, parallelogram, trapezoid, triangles, L-shape. Sizes typed in m, cm or mm. | ✅ |
| F-48 | **Object layers**: every surface, line and item is its own layer (lines: distances and area sides, named after their area) next to the DXF layers; search by name, show/hide with an eye (screen only, exports keep all), drag the grip to change what draws on top (one drag = one undo) (within surfaces, within items), rename. | ✅ |
| F-49 | **Grid and snap to grid**: grid off / dots / lines (⋮ menu), spacing follows zoom (0,05 m–1 km, major line every 10). Snap to grid places points on the visible grid when no drawing point is in reach. | ✅ |
| F-50 | **North from a compass**: select a wall, hold the compass along it (ends numbered 1 → 2 on the plan) and type the reading; with nothing selected the reading is for the top of the plan. North is saved with the project, shown as an arrow, and each selected line shows its bearing. Optional north-up view turns the plan; off = the plan as drawn. | ✅ Declination not handled (compass = magnetic north) |
| F-51 | **Phone as compass**: in the North dialog, lay the phone flat along the wall (or towards the plan's top) and use its live, smoothed reading; warns when the magnetometer needs calibrating. | ✅ Magnetic north, a few degrees |
| F-52 | **Site location (optional)**: on request, one GPS fix from the phone is saved with the plan and written into the report's AI prompt (WGS84 "lat, lon" + accuracy), with Copy and Open in maps. Never fetched without the user tapping. | ✅ Single fix, ±GPS accuracy |
| F-53 | **Text and line size**: view setting for label size and line thickness on the plan (50–200 %); does not change the DXF or exports. | ✅ |
| F-54 | **Direct editing**: drag a line end or area corner (Select mode) to move it; drawn lengths and areas update, shared corners move together. Press and hold anything for a menu: Edit, Duplicate, Move, Name and colour, Measure it, Delete (with Undo). DXF dimensions stay read-only. | ✅ |
| F-55 | **Use the measurement**: a red (conflict) line opened in the slid-up list offers "Use … and redraw"; an area side or diagonal redraws the whole area from its lengths, a lone line moves its end. Only from the expanded list, so a value is never overridden by accident; one Undo step; DXF dimensions stay read-only. | ✅ |
| F-56 | **Settings screen**: grid, snap to grid, text and line size, tolerance (interior, exterior, custom) and decimal comma live on their own screen, opened from the menu; the menu keeps only actions on the plan. | ✅ |
| F-57 | **Rooms and wall thickness**: Room and L-shaped room items; every building has a wall thickness (masonry presets 0,115–0,365 m, 0 = plain lines). Rooms put the walls outside the measured inside size, buildings inside their outline. Drawn as a wall band on the plan, in the PDF and as two loops in the DXF. | ✅ |
| F-58 | **Doors**: hinged, double, double-acting, sliding, double sliding, pocket, folding, revolving, up-and-over, sectional, roller and plain opening, drawn the CAD way (jambs, leaf, swing arc); DIN 18101 widths. A door is a line by default; an optional leaf thickness draws it as a slab. Flip hinge side and swing side. | ✅ |
| F-59 | **Door snapping**: a door added or moved near a building, shape or fence sits in its wall, turns with it, takes its thickness and cuts the opening; it stays inside the wall's ends. Off per door ("Snap to walls") for a door on its own. | ✅ Doors do not follow when the wall moves; no snap to DXF lines |
| F-60 | **Furniture and fittings**: 25 household items (beds, sofa, tables, chairs, kitchen units, sanitary, radiator, stairs) with plan symbols. | ✅ |
| F-61 | **Heights**: every item can hold a height (rooms 2,5 m, doors 2,01 m by default) for a later 3D view. | ✅ Typed only; no 3D view yet |
| F-62 | **Tilted shots**: the keypad takes the tilt shown on the meter and saves the distance across or the height (slope × cos / sin), because the meter sends only the slope distance. | ✅ Tilt typed, not received |
| F-63 | **3D view** (menu → 3D view): the sketch's walls stand to their height with door openings and lintels; furniture uses CC0 Kenney models stretched to the item's measured size, other items are blocks at their height in their plan colour; doors show a closed leaf; flat matte light, drag to orbit, pinch to zoom. SceneView 2.3 (Apache-2.0, Filament); meshes built in `:core:measure` around a local origin. | ✅ Sketch items only (no DXF lines yet) |
| F-64 | **Measure in 3D**: the 3D view replaces the plan in the same screen (map button or menu goes back). A tap picks what's under the finger: Select picks a line or opens an item, 2-Point, Area and Connect place points. The selected line is measured with the meter, keypad or Shoot exactly as on the plan, and the 3D view redraws. Lines are ribbons coloured by state: amber selected, red conflict, green measured, slate unmeasured; an item's size shows along its top while selected. | ✅ |

### Out of scope (for now)

AR measuring, cloud sync, moving or reshaping in 3D (measuring in 3D is F-64), rendering of hatches, editing arbitrary CAD entities, DWG import.

## 5. Non-functional requirements

| ID | Requirement |
|----|-------------|
| N-01 | 60 fps pan/zoom with 20k entities on a mid-range phone (2022). |
| N-02 | Coordinates stored as `Double`. Rendering is relative to a local origin, so float32 GPU precision never sees UTM magnitudes. |
| N-03 | Fully offline. No account. No analytics without opt-in. |
| N-04 | Outdoor legibility: a high-contrast "Sun" theme, touch targets ≥ 56 dp for primary actions. See [DESIGN.md](DESIGN.md). |
| N-05 | A BLE reading appears on screen < 300 ms after arrival. |
| N-06 | Never lose a reading: every frame is persisted (raw and parsed) before any UI work. |
| N-07 | Round-trip: export → re-import gives identical original entities (verified by handle and geometry hash). |
| N-08 | minSdk 26, targetSdk latest stable. Android 12+ Bluetooth permissions (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`). |

## 6. Success criteria

- Measure the 158 existing dimensions of `AmMoore19D_Lageplan_A4_Ver7.dxf` on site in < 45 min.
- Exported DXF opens cleanly in AutoCAD, LibreCAD and BricsCAD with the measured layer separate.
