# Feature Scan: Similar Apps and Open-Source Projects (2026-12-12)

What other laser-meter floor-plan apps do, what open-source code exists, and what we take. It complements [ZHOUSE_STUDY.md](ZHOUSE_STUDY.md). No code was copied: we re-implement from documented facts and credit the source.

## 1. Commercial apps

| App | Notable features | Take? | Our version |
|-----|------------------|-------|-------------|
| **Leica DISTO Plan** | Smart Room (draws as you measure in sequence, needs the meter's own sensor); door and window cutouts; DXF/DWG export; **auto-scale** (line lengths adjusted to the readings); **Diagonal** function for accuracy | Yes, partly | Auto-scale = F-20; diagonal check = F-22 (extended to show how far a rectangle is out of square); cutouts = F-35. No DWG: DXF opens everywhere. |
| **Bosch MeasureOn** | Bluetooth link; floor and wall areas, perimeters; only doors and windows as objects, few exports | Little | Shows that areas + perimeter are the baseline (we have F-10). |
| **magicplan** | Supports ~30 meters across 8 brands ("PrecisionLink"); per-element "Change measurement → Laser → Done"; photos, notes, checklists, PDF reports; subscription | Yes | Brand coverage → new Leica and Bosch parsers (below). Photos = F-33, notes on slots already exist, PDF report = F-13. Our tap-then-shoot with auto-advance (F-30) needs fewer taps than their dialog. |
| **OrthoGraph** | Freehand sketch recognised as walls; every reading updates the plan at once; diagonals for accuracy; DXF/PDF/XLSX export | Partly | Live update = our slot → reading flow. XLSX not needed: the CSV opens in Excel. |
| **SiteDraw** | Rooms from typed or Leica lengths with swipe direction; doors chain rooms together | No | We start from an existing DXF, so rooms are already placed. |
| **Floor Plan Creator** (Android) | Bluetooth **Classic and BLE** meters; notes that Leica X3/X4 can show up as a **Bluetooth keyboard** | Yes | Keyboard-mode meters = new F-39. Classic SPP: only if the A-100 turns out to use it. |
| Plotlay, vPlan, RoomScan, CamToPlan | AR / LiDAR scanning | No | Out of scope (PRD). |

## 2. Open-source projects

| Project | What it gives | Licence | Use |
|---------|---------------|---------|-----|
| [ketan/Bosch-GLM50C-Rangefinder](https://github.com/ketan/Bosch-GLM50C-Rangefinder) | Bosch GLM 50C BLE: characteristic `02a6c0d1-0451-4000-b000-fb3210111989`, setup write `C0 55 02 01 00 1A`, result frame `C0 55 10 06 …`, float32 LE metres at byte 7 | BSD-3-Clause | **Done:** `BoschGlmParser` + profile, our own code. |
| [FablabPPR/leica-disto-transfer](https://github.com/FablabPPR/leica-disto-transfer) | Leica DISTO D1/D110: service `3ab10100-…`, distance `3ab10101-…` as float32 LE, unit `3ab10102-…`, command `3ab10109-…` | None ("personal and educational use") | Facts only. **Done:** `LeicaDistoParser` (we had the UUIDs from ZHouse but parsed them as text). |
| [piannucci/pymtprotocol](https://github.com/piannucci/pymtprotocol) | Bosch GLM 100 C "MT" protocol: service `00005301-0000-0041-5253-534F46540000`, CRC-8 (init 0xAA, poly 0xA6); result record also carries angle and compass heading | None stated | Not used. Note only: older Bosch meters need this framing; add when someone has one. |
| [lemmingapex/trilateration](https://github.com/lemmingapex/trilateration) | Position from distances (Levenberg–Marquardt via Apache Commons Math) | MIT | Candidate for F-21 / F-36. Simpler: our own small Gauss–Newton in `:core:geometry`, since plans have a few hundred points at most. |
| GNU Gama, JAG3D, SALSA | Full survey-network least squares | GPL | **Do not embed** (licence). Useful as references to check our F-21 results. |

No open-source Android app does "DXF + Bluetooth laser". The closest are protocol notes and desktop relays, so our app fills a real gap.

## 3. What changed now

- `LeicaDistoParser` and `BoschGlmParser` in `core/measure/.../device/Frames.kt`, with tests in `FrameParsingTest`.
- `BleProfile` now carries its own binary `parser` and a `setupCommand`. Binary notifications skip the newline assembler, because a float can contain the byte 0x0A.
- Profiles are also matched by characteristic UUID (the Bosch service UUID is inferred).
- Leica and Bosch formats are **unverified on real hardware**. The "Learn device" raw view shows the bytes if they don't match.

## 4. Added to the PRD

- **F-39** Keyboard-mode meters (HID): a number followed by Enter from a Bluetooth keyboard device becomes a reading for the active slot.
- **F-22** extended: for a 4-sided area with a measured diagonal, show how far it is out of square in mm (Leica "Diagonal").
- **F-21** note: own solver; GPL libraries only for cross-checking.

## 5. Exterior assets: Planner 5D and garden planners (2026-12-12)

Planner 5D (Android, studied hands-on on a test project):
- Start: from scratch, home scanner, upload a plan, smart wizard. The editor has a minor/major grid, a default 5 × 5 m room with edge lengths and "Room (25 m²)" in its centre, a white pill toolbar on the right, and an undo/redo pill.
- Catalogue drawer tabs: Rooms, Construction, Interior, Exterior, Search. Exterior groups: paths and lawns (shape presets), patio furniture, trees and plants, garage (cars), pool, lighting, outdoor activities (grill, trampoline, basketball hoop …).
- Most items are paywalled, and three promo pop-ups appear, one with a countdown.
- Size is a "Scale %" slider plus rotation, with no metres. The default tree is huge and hides the plan.
- Selection shows a floating toolbar (properties, duplicate, flip, delete) and on-canvas handles. An ambiguous tap opens an item chooser.

Other apps, from their stores and help pages:
- magicplan land survey: buildings, terrain, easements, fences, pools and sheds, plus each building's distance to the boundary.
- Yard Planner: reviews complain that objects can't be stretched and the land size can't be set.
- Gardena myGarden: surfaces (not rotatable) and regular objects.

What we took: groups like Planner 5D's exterior tab; duplicate and delete in the editor; one tools pill. What we did differently: every size in metres, typed or measured (the gap reviewers complain about); typical real sizes (a tree is a Ø 5 m crown); no paywall or pop-ups; items export to DXF.

