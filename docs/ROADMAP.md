# Roadmap

## Status (2026-12-12)

| Milestone | State |
|-----------|-------|
| M0 Foundations | ✅ Gradle 8.11 wrapper, version catalog, 4 modules, fixtures script, `./gradlew check` green. No CI yet. |
| M1 See the plan | ✅ code, untested on a device: reader (LINE/LWPOLYLINE+bulge/POLYLINE/CIRCLE/ARC/TEXT/MTEXT/DIMENSION/INSERT), canvas, pan/zoom/fit, layers, 3 themes |
| M2 Slots and selection | ✅ code: 158/158 dims detected on the real Lageplan; snapping, axis locks, loupe, list. Needs a device test. |
| M3 Device | 🟡 BLE multi-profile client, learn view, demo meter, inbox, reading log. **Blocked on the A-100** for the frame format. |
| M4 Manual / polygon / auto-connect | 🟡 keypad + expressions + tape/manual, polygon with side and diagonal slots, auto-connect (chain/loop/all/tree). Fan-area from measured lengths exists in core but isn't shown in the UI yet. |
| M5 Export | 🟡 patch-written DXF + CSV. Missing: real DIMENSION entities, PDF, project autosave (F-14). |
| Review 12-12 | ✅ ponytail + design review fixes, JVM simulation with screenshots ([REVIEW_2026-12-12.md](REVIEW_2026-12-12.md)). Next: **project autosave (F-14)**, TalkBack nodes for slots, German strings, undo snackbar, measured polygon area, removing the unused model fields once F-21 is decided |
| Feature scan 12-12 | ✅ Leica + Bosch binary parsers (F-40), [FEATURE_SCAN.md](FEATURE_SCAN.md). Next from the scan: keyboard-mode meters (F-39), out-of-square check (F-22) |
| Build 12-12 (pm) | ✅ project autosave + reopen last plan + Start over (F-14); keyboard-mode meters (F-39); measured area, out-of-square, "measure its missing lengths" (F-10/F-22). 95 tests. Next: TalkBack nodes for slots, German strings, undo snackbar, photos (F-33), PDF report (F-13), least squares (F-21) |
| Photos 12-12 | ✅ F-33 photos with markup, in the PDF with an AI-assistant brief; sheet fixes (filters scroll, list stays on screen, opaque strip behind 3-button nav), result labels dodge drawing texts, PDF markers no longer overlap, keypad opens the number pad. 125 tests. Photo pin on the plan added. Next: check the camera path on a phone with a test shot |
| ZHouse + report 12-12 | ✅ hands-on ZHouse walkthrough on a real phone ([ZHOUSE_STUDY](ZHOUSE_STUDY.md) §3); PDF measurement report (F-13) in the Export, 107 tests. Next: keypad Bluetooth key (fill the open keypad from the meter), measured-face choice for thick walls, stake-out (F-41), report on a real device |
| M6, M7 | ⏳ not started, except guided queue (F-30), tolerance presets (F-37) and demo mode (F-38) |

Every milestone runs the project loop (see [CLAUDE.md](../CLAUDE.md#workflow)): **plan → test → implement → review → verify → remember → improve**. A milestone is done only when its *Verify* checklist passes on a real device.

## M0 — Foundations (no UI value yet)
- Gradle KTS skeleton, version catalog, modules from [ARCHITECTURE.md](ARCHITECTURE.md) §2, CI (build + unit tests + lint).
- `.gitignore` for Android. A `tools/fixtures/` script generates the synthetic DXFs (DXF_SPEC §6).
- **Verify:** `./gradlew check` is green, and the fixtures are generated.

## M1 — See the plan (F-01, F-02)
- `:core:dxf` tokenizer, entity model for LINE/LWPOLYLINE/CIRCLE/ARC/TEXT, CP1252/UTF-8 decoding.
- Canvas rendering with local origin; pan/zoom/fit; layers panel.
- **Verify:** the Ver7 sample renders identically to LibreCAD (side-by-side screenshot), 60 fps pan.

## M2 — Slots and selection (F-03, F-04, F-05, F-06, F-12)
- Exploded and native dimension detection, with precision/recall tests on fixtures.
- SnapEngine + spatial grid. Two-point selection with rubber-band preview, axis locks and loupe.
- Measurement list sheet.
- **Verify:** Ver7 → ≥ 150 of 158 dims detected automatically, the rest selectable by hand.

## M3 — Device (F-07, F-08, F-38)
- BLE scan/connect per [BLE_PROTOCOL.md](BLE_PROTOCOL.md), FrameParser with captured frames, fake device, inbox.
- **Verify:** 50 consecutive shots with the real A-100, zero lost readings, < 300 ms to screen.

## M4 — Manual, polygon, auto-connect (F-09, F-10, F-11)
- Keypad with expressions, wall-thickness tags; polygon area and diagonal prompt; auto-connect modes.
- **Verify:** garden shed polygon measured → area matches the tape-measured reference within 1%.

## M5 — Export (F-13, F-14)
- Patch writer, new layers, DIMENSION entities, CSV/PDF report, autosave, undo/redo.
- **Verify:** export opens cleanly in AutoCAD/BricsCAD/LibreCAD; `ezdxf audit` reports 0 errors; round-trip test passes.

## M6 — Refinement (F-20 … F-23)
- Simple slide-to-length, then least-squares network adjustment with residuals; closure check; conflict policy.

## M7 — Field extras (F-30 … F-37)
- Guided queue + TTS, indirect height, angle capture, photos, compass/LaBan overlay, openings quick-add, room mode, tolerance presets.

## M8 — Sketch on site (F-42 … F-45) ✅ code, field test pending
- Angle lock, new sketch project with metre grid, exterior item library with typed/measured sizes, scale bar, lucide icons.
- Next: snap a sketch line's start to another sketch line so chains move together (constraint graph); item photos; a "measure all items" guided run.

## Field-test checklist (every milestone from M3)
- [ ] Bright sunlight readability (Sun theme)
- [ ] Operable with gloves
- [ ] Phone locked/unlocked mid-session → device reconnects, no lost reading
- [ ] Airplane mode → everything works
- [ ] Battery drain < 10%/hour with BLE active

### M9 — layers, grid, north (done, phone-tested, not committed)
- [x] Surfaces and items as layers: search, eye, drag to reorder, rename (F-48)
- [x] Grid off/dots/lines, snap to grid (F-49)
- [x] North from a compass reading, north arrow, bearings, north-up view (F-50)
- [x] Plan lettering in osifont (ISO 3098)
- [ ] Debt: items always above surfaces; hidden layers not saved; magnetic declination; fence posts sit under the active slot line; per-edge slots for slanted shapes

### M10 — rooms, doors, furniture (done, phone-tested, not committed)
- [x] Rooms and wall thickness on buildings (F-57)
- [x] CAD doors, 12 kinds, flips, optional leaf thickness (F-58)
- [x] Doors snap into walls of buildings, shapes and fences; off per door (F-59)
- [x] Furniture and fittings catalogue with symbols (F-60)
- [x] Item heights stored (F-61); tilted shots typed in the keypad (F-62)
- [x] Item colours lifted to 3:1 on Blueprint and dark canvases
- [x] 3D view on SceneView 2.3, flat light, plan colours (F-63)
- [x] CC0 furniture models in 3D (Kenney Furniture Kit); doors as closed leaves (F-63)
- [x] Custom item colour: wheel, hex or R, G, B (F-47)
- [x] Select, draw and measure lines in the 3D view (F-64)
- [ ] Next: DXF drawing lines in 3D (only measurable lines show now); heights as measurable lines; DXF lines in 3D; windows; doors follow their wall; snap doors to DXF lines; cross-laser helpers (level-line heights, stake-out)
