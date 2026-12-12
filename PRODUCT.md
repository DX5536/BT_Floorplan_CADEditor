# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
One person: the project owner, on site for their own client work (site plans and floor plans, gardens included). They stand outdoors, often in bright sunlight and sometimes wearing gloves, with the laser meter in one hand and the phone in the other. They know CAD layer conventions, including German layer names like `GEBAEUDE`, `GRENZE` and `BEMASSUNG`, but don't use CAD on the phone. No public release is planned.

## Product Purpose
The app turns rough or inherited plans into plans backed by real measurements. It has two equal entry points:
1. **Check an existing DXF.** Open the plan, tap a dimension or two points, shoot it with the Bluetooth laser (or read the tape, or type it), and see the difference against the drawing.
2. **Sketch a site from zero.** Rough out lines and items (buildings, trees, beds, play equipment) on site, then refine each size with the meter.

Both end in a new DXF, a PDF report and a CSV, plus a brief that another AI assistant can use to produce the corrected drawing.

Success means leaving the site with every needed distance measured and attached to the right line, and never touching the source file.

## Positioning
Comparable apps cover only part of this:
- ZHouse pairs with the same meter but only draws new rooms.
- Planner 5D and similar planners focus on interiors and size items by percent or by eye.

This app loads an existing DXF and refines it with laser readings. It also treats exteriors as first class: every item size is typed or measured in metres.

## Operating Context
- **Hardware:** a ZHENBING A-100 combined laser, 5 m tape, cross-line laser and inclinometer, over BLE. Also keyboard-mode meters. A demo meter covers testing.
- **Input files:** DXF R12–R2018 site and floor plans, often in UTM coordinates.
- **On site:** offline, outdoors, one-handed.
- **Output:** a new DXF on extra layers (`MESS_ERGEBNIS`, `MESS_DELTA`, `SKIZZE`), a PDF report with photos and the AI-assistant brief, and a CSV.
- **Review:** in CAD and GitKraken afterwards.

## Capabilities and Constraints
- The source DXF is read-only; exports always go to a new file.
- Coordinates are world-space `Double`, offset by a local origin before rendering.
- Every BLE frame is persisted before the UI handles it.
- Units are metres internally, shown with a decimal comma.
- Requirement IDs (`F-xx`, `N-xx`) live in [docs/PRD.md](docs/PRD.md).
- Never commit client data, device serials or decompiled third-party code.
- Stack: Kotlin and Jetpack Compose (Material 3), plus pure-JVM core modules.
- Undecided: tablet layout, and whether the app is ever shared beyond the owner.

## Brand Commitments
- Name: BT Floorplan.
- UI language: English only. DXF layer names stay as they are in the file (often German).
- Voice: plain, verb-first, sentence-case labels for someone working under field conditions.
- Icons: Lucide (ISC licence).

## Evidence on Hand
- Synthetic sample plan and demo meter in the app.
- Protocol notes in [docs/BLE_PROTOCOL.md](docs/BLE_PROTOCOL.md) and [docs/ZHOUSE_STUDY.md](docs/ZHOUSE_STUDY.md).
- Competitor scan in [docs/FEATURE_SCAN.md](docs/FEATURE_SCAN.md).
- No users, testimonials or metrics beyond the owner: none should be invented.

## Product Principles
1. The measurement is the truth. The drawing and the sketch are hypotheses that a reading confirms or corrects.
2. Never lose a reading, and never touch the source.
3. One hand, bright sun, gloves: every action must work in those conditions.
4. Exteriors are first class: real sizes in metres, not scale sliders.
5. Hand off cleanly: the outputs must be usable in CAD and by an AI assistant without the app.

## Accessibility & Inclusion
- 48 dp minimum touch targets.
- High-contrast themes for sunlight.
- Motion is transform-only and stops when system animations are off.
- Status is never shown by colour alone: icons and text go with it.
