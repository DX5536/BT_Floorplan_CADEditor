# BT Floorplan

**Check and correct an existing plan on site with a Bluetooth laser meter.**

BT Floorplan is an Android app for surveyors, planners and builders. Open a DXF site plan or floor plan on your phone and tap the distance you want to check. Shoot it with a Bluetooth laser distance meter, read it off a tape, or type it in. The value lands on that line. At the end you export a new DXF and a PDF report with every measurement documented. The source file is never changed.

Have no plan? Start a **sketch** on site: drop rooms, doors, fences and furniture in roughly, then measure each one to its real size.

<p align="center">
  <img src="docs/screenshots/measure.png" width="260" alt="Plan screen in Blueprint theme: a room with measured sides in green and the selected wall's reading, 3,683 m, in the measuring sheet">
  <img src="docs/screenshots/view3d.png" width="260" alt="The same room in the 3D view, with walls standing to their height and a door">
  <img src="docs/screenshots/night.png" width="260" alt="The plan in the Night theme">
</p>

> **Status: early build (v0.1.0).** Usable on a phone with manual entry, tape readings and the built-in demo meter. Bluetooth support is in place, but the reading format of the target laser meter still has to be captured from a real device ([BLE_PROTOCOL](docs/BLE_PROTOCOL.md)). Progress: [ROADMAP](docs/ROADMAP.md).

## Why

Apps that pair with laser meters, such as ZHouse, draw new rooms from scratch. People who already have a plan, such as a *Lageplan* or an old floor plan, need to **verify and refine** it on site. That is the gap BT Floorplan fills.

## Features

**Plans**
- Opens ASCII DXF R12–R2018, including UTM-referenced site plans. Supports lines, polylines with arcs, circles, arcs, text, blocks and dimensions.
- Finds existing dimensions, including "exploded" ones (a line plus a number), and makes each a measurable line.
- Pan, zoom and fit. Layers to show, hide, rename and reorder DXF layers and your own surfaces, lines and items.
- Three themes: **Blueprint**, **Sunlight** (high contrast for outdoors) and **Night**.

**Measuring**
- **Select** an existing line, or draw a new one in **2-Point** mode. Snapping to ends, midpoints and edges, axis locks and a loupe help you place it.
- **Area** mode: tap the corners of a surface. You get its area and perimeter, and the app asks for the diagonals it needs to fix the shape.
- **Connect** mode: link several points into chains or loops of computed distances.
- Readings come from the laser meter, the tape, or the keypad. The keypad takes m, cm or mm, a decimal comma and sums like `0,24+0,015`.
- Tilted shot? Type the tilt shown on the meter and the app saves the level distance or the height.
- Conflicting readings turn the line red and let you keep the latest, the first or the average.
- A reading that lands with no line selected waits in the **Inbox**. Tap it to use it, use the bin icon to delete it, or hold to select several. Undo brings deleted readings back.

**Sketching on site**
- A library of about 40 site items (buildings, garages, sheds, paths, plants, water, play), fences and walls. Also 25 furniture items and 12 door types.
- Doors snap into walls, take the wall's thickness and cut the opening.
- A **3D view** shows walls at their height with openings, and you can measure in it too.
- North arrow from a compass reading or the phone's own compass, and an optional GPS fix for the site.

**Export**
- A new DXF (`<name>_measured_<date>.dxf`) with a separate `MESS_ERGEBNIS` layer holding the results. Your original entities stay untouched.
- A PDF report: summary, a zoomed plan with numbered markers, tables of distances and areas, your photos, and a page you can paste into an AI assistant.
- A CSV of all readings.

<p align="center">
  <img src="docs/screenshots/layers.png" width="260" alt="Layers sheet listing lines, items and drawing layers, each with an eye toggle">
  <img src="docs/screenshots/catalogue.png" width="260" alt="Add an item catalogue with basic shapes and buildings and rooms">
</p>

## How to use it

1. **Open a plan.** On the start screen tap **Open DXF** and pick a file, or start a **New sketch** from the ⋮ menu. No meter or DXF at hand? Tap **Try a sample plan with the demo meter**.
2. **Connect the meter.** Tap the **No meter** chip at the top left and pick your device. Meters that pair as a Bluetooth keyboard also work: their typed value becomes a reading.
3. **Pick what to measure.** In **Select** mode tap a line. Or switch to **2-Point** and drag from one point to another. The bottom sheet shows the drawn length and the bearing.
4. **Measure it.** Press the meter's button, or tap **Shoot** to trigger it from the phone. Use **Keypad** for tape or hand-typed values, and **Skip** to move on. Measured lines turn green with a ✓, and conflicts turn red with a ✗.
5. **Areas and items.** Use **Area** for surfaces. Tap **+** to add a room, door, fence or furniture, then type or measure its size.
6. **Check your progress.** Slide the bottom sheet up for the list: filter it by unmeasured, measured or conflict, and tap a row to jump to it on the plan. The title bar shows how many lines are measured (for example `3/5 measured · ±5 mm`).
7. **Export.** ⋮ menu → **Export DXF, PDF and CSV**. Your work also saves automatically, and the last plan reopens when you start the app again.

Tolerance, grid, snap to grid, text size and the decimal comma are in ⋮ → **Settings**.

## Download

Get the APK from the [Releases](https://github.com/DX5536/BT_Floorplan_CADEditor/releases) page and open it on your phone. You may need to allow installs from your browser or file manager first.

## Build

You need JDK 17 and the Android SDK (platform 35). `local.properties` must point `sdk.dir` to the SDK. The app runs on Android 8.0 (API 26) and newer.

```
./gradlew check                 # unit tests + Android lint for all modules
./gradlew :app:installDebug     # install on a connected phone
./gradlew :app:assembleDebug    # APK in app/build/outputs/apk/debug/
./gradlew :core:dxf:test        # fast loop for parser work
```

Optional check against a real plan of your own (never committed):

```
DXF_SAMPLE="path/to/plan.dxf" ./gradlew :core:dxf:test --tests "*RealSample*"
```

### Releases (CI)

[`.github/workflows/build.yml`](.github/workflows/build.yml) runs the tests and builds both APKs on every push and pull request. To publish one, merge into `main`, then on GitHub go to **Releases → Draft a new release**. Create a tag such as `v0.1.0` on `main` and publish. The workflow builds the debug and release APKs and attaches them to that release.

The release APK is signed with your own key if these repository secrets are set: `RELEASE_KEYSTORE_BASE64` (the `.jks` file, base64), `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`. Without them it falls back to the debug key, so it still installs, but Android won't let a later build signed with your real key update it.

## Project layout

| Module | What it holds |
|--------|---------------|
| `app` | Jetpack Compose UI: plan canvas, measuring sheet, 3D view, settings, export |
| `core:dxf` | DXF reader and writer, dimension detection |
| `core:geometry` | Snapping, axis locks, geometry helpers |
| `core:measure` | Measuring session, readings, meter parsers, 3D model |

Coordinates are `Double` in world space. They are shifted to a local origin before they reach the GPU, so UTM-sized plans don't jitter.

## Docs

| Doc | Contents |
|-----|----------|
| [PRD](docs/PRD.md) | Requirements with F-/N- IDs |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | Stack, modules, data model, flows |
| [DXF_SPEC](docs/DXF_SPEC.md) | DXF parsing, dimension detection, writing |
| [BLE_PROTOCOL](docs/BLE_PROTOCOL.md) | Laser meter Bluetooth protocol |
| [DESIGN](docs/DESIGN.md) | Visual, interaction and motion direction |
| [ROADMAP](docs/ROADMAP.md) | Milestones and field-test checklist |
| [DECISIONS](docs/DECISIONS.md) | Decisions and gotchas log |
| [FEATURE_SCAN](docs/FEATURE_SCAN.md) | Similar apps and what we take from them |
| [ZHOUSE_STUDY](docs/ZHOUSE_STUDY.md) | What we learned from ZHouse |
| [THIRD_PARTY](docs/THIRD_PARTY.md) | Fonts, icons and 3D models used, with licences |

## Contributing

Issues and pull requests are welcome. Please reference the requirement IDs (`F-xx`, `N-xx`) in commits and tests, and never commit client plans or device captures with serial numbers. Use the synthetic fixtures instead ([DXF_SPEC §6](docs/DXF_SPEC.md)). Agent and workflow rules are in [CLAUDE.md](CLAUDE.md).

## Licence

[MIT](LICENSE). Third-party assets keep their own licences ([THIRD_PARTY](docs/THIRD_PARTY.md)).
