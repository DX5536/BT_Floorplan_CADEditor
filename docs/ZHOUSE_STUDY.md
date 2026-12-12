# ZHouse Study: What to Learn, What to Skip

ZHouse 25.7.10 (`com.zbj.zhouse`) is a Chinese floor-plan and home-design super-app that pairs with Bluetooth laser meters. We studied its manifest, resources and Unity bridge (2026-12-12) for **interoperability and feature ideas**. Its Java code is packed and wasn't read (see [BLE_PROTOCOL.md](BLE_PROTOCOL.md) §1). No ZHouse code or assets are copied into this repo.

## 1. ZHouse features and our position

| ZHouse feature | Adopt? | Our version |
|----------------|--------|-------------|
| Draw walls with a cursor, fill lengths from the meter | **Yes, adapted** | We start from an *existing DXF* instead: tap a slot → shoot (F-04/F-05) |
| "Precise re-measure" walk-through that locks each measured wall | **Yes** | Guided measuring queue (F-30) |
| Single-head and **two-head** meters | **Yes** | `LaserDevice` supports dual readings later; architecture leaves room |
| Remote trigger from the phone | **Yes** | `LaserDevice.trigger()`, a big "Shoot" button in the sheet |
| Arcs from 3-point depth; angles via law of cosines or gyroscope | **Yes** | Indirect measurements (F-31); angle from three distances in the polygon tool |
| Wall height and thickness, beams, pillars | **Partly** | Manual entry with tags (F-09); no 3D |
| Openings (doors, windows) | **Yes** | Openings quick-add (F-35) |
| Area list | **Yes** | Polygon areas (F-10) + export report |
| CAD export | **Yes, better** | Patch-writing DXF that keeps the original intact (F-13) |
| Reference lines with distance and angle | **Yes** | Auto-connect + computed lines (F-11) |
| Photo quick-measure and annotation | **Yes** | Photo attachment per measurement (F-33) |
| Feng-shui compass (罗盘, *La bàn* in Vietnamese) | **Yes** | Compass/north overlay for the LaBan plan variant (F-34) |
| Tracing underlay, AI recognition from an image | Later | Possibly import a PDF/PNG underlay to trace |
| LiDAR / AR scan | No | Out of scope |
| 3D, VR, panoramas, rendering, furnishing, budget, shop, IM, live streaming | No | Not our product |
| Accounts, VIP, meter-bound licences | No | Offline, no account (N-03) |

## 2. UX lessons

1. **Lock what's been measured.** ZHouse's re-measure flow marks each wall done. We show this with slot states and colours ([DESIGN.md](DESIGN.md) §3).
2. **Only lengths go into geometry.** ZHouse drops non-length BLE data. We keep everything (angle and tilt go to `Reading.tiltDeg`) but apply only distances to geometry by default.
3. **Metres across the bridge.** One internal unit, converted at the edges.
4. **Brand coverage matters.** ZHouse supports DISTO, SNDWAY, Tacklife and POPOMAN. A pluggable parser and the "Learn device" screen let us add brands without new releases of the core.

## 3. Hands-on walkthrough (2026-12-12, ZHouse on the user's phone, driven over adb)

No account, no purchase, no meter connected. A scratch room was drawn and discarded with "Exit directly"; nothing was saved.

### What the app does

| Area | Observed | Take? |
|------|----------|-------|
| **Home** | Plan list · Toolbox · Help (web, did not load offline) | — |
| **Toolbox** | *Snapshot*: draw dimension lines on a photo, values from the meter, photos in folders. *720*: panoramas. *Materials*. *Two-way laser*: meter remote with unit switch, front/back reference, modes distance / **stake-out** (repeat a step length, counter "0/10") / area / volume, and a history list | Snapshot → F-33 (measure on the photo). Stake-out → new idea F-41 |
| **Drawing** | Drag a cursor to draw walls; blue dashed **alignment guides** through the cursor; live length pill ("L 3160"); arrows pick which wall face is the measured one (red line); closing a loop makes a room automatically | We have snapping + axis locks (F-06). The "which face" choice matters for thick walls |
| **Room** | Auto name "Room1", height 2800, area "S≈8 m²". Two **dimension chains** per side: outside (3160) and clear inside (2760). Room attributes: name, height, type indoor / terrace / outdoor. Camera button per room | Room type affects area: useful for the report later |
| **Wall** | Tap → length shown; tools: edit, make arc, split, add point, height/thickness; quick buttons door / window / edit / delete | — |
| **Wall length editor** | Big in-app keypad (not the system one) with a **Bluetooth key** that fills the value from the meter; **a lock on each wall end** decides which end stays fixed; "Shift walls" moves the connected walls along; calculator; tabs length / thickness (+ which side it grows) / wall type with CAD hatches (masonry, shear wall, lightweight, glass…) | Lock-an-end = our F-20 design, confirmed. Bluetooth key on the keypad: cheap and good (keypad open → next meter value fills the field) |
| **Door / window** | Drops in centred; shows L / W / H; **editable distances to both corners on both faces** (inside 930, outside 1130); editor shows a picture with the edge being entered **highlighted in red**; fields length, width, height, **height above floor**; flip, mirror, copy, hide | F-35: offset from corner on the face you measured from, sill height. Red-edge picture = good keypad context |
| **Components** | Doors, windows, beams/pipes, electrical, plumbing, stairs, fire equipment, "Notes" | Notes only (we have slot notes) |
| **Settings** | Storey height, slab 120, default wall 200; preferences *Round up*, *Auto snap*, *Auto-scale*, *Survey model edit*; visibility toggles (grid, ruler, walls, notes, room names, area info) | Visibility toggles ≈ our layer panel. Rounding preference → report decimals |
| **Area list (m²), CAD export** | Behind a membership (US$ 68.99 "Design" package) | Our report and DXF export are free and offline: a selling point |
| **Save** | Name, floor, auto room summary ("1 bedroom 0 living 0 bathroom"); "Saved to the cloud" toast while editing | We stay offline (N-03) |

### Snapshot (photo field record), looked at 2026-12-12
Toolbox → *Snapshot* opens a start page with "camera shot", "Select Image" and "Create folder". Its intro picture shows red dimension lines with values drawn on a site photo and a dashed callout to a label. The camera and gallery were **not** opened (they would have shown the user's surroundings or private photos), so the editor tools come from the app's own text resources: *text*, *ruler* (a dimension line with a value), *picture*; a note per photo ("remark", up to 30 characters) and longer text up to 500; photos sorted into folders ("Field record"); optional watermark; cloud upload.

**Take:** photo per plan or per slot, freehand pen + a ruler line with a typed length + text label, a short note, the original kept next to the marked-up copy. **Skip:** folders, watermark, cloud upload.

### What this means for the PDF report (F-13)
ZHouse's own report is paid, so we can't copy it. What users get from it is clear from the editor: per-room name, area and height, dimensions in mm, and the plan. Ours adds what ZHouse lacks: drawn vs measured with Δ and status, the source (laser/tape/manual) and time of every reading, the out-of-square check, and the inbox of unassigned readings.

### New backlog items from the walkthrough
- **F-41 Stake-out**: enter a step length; the app shows the next target distance and counts points while the user walks the meter (ZHouse two-way meter mode).
- **Keypad Bluetooth key** (F-09): while the keypad is open, the next meter reading fills the field instead of landing on a slot.
- **Measured face** (F-35/F-20): for thick walls, say whether a reading is to the inside or outside face.

## 4. Evidence

Raw notes (manifest, component list, resource strings, Unity bridge names) and the walkthrough screenshots are in the session scratchpad, not in the repo (they show the user's phone). Re-run the analysis on a **complete** APK (`adb pull` from a phone where ZHouse is installed) if more detail is needed.
