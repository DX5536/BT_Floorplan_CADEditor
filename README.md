# BT Floorplan CAD Editor

Android app to **open an existing DXF plan, tap what you want to check, shoot it with a Bluetooth laser distance meter** (or tape / manual entry), and export a corrected DXF with every measurement documented.

> Status: **early build** (M0–M2 done, M3–M5 partly). Works with the built-in demo meter; the real laser meter's data format still has to be captured. See [docs/ROADMAP.md](docs/ROADMAP.md).

## Build

Requires JDK 17 and the Android SDK (platform 35). `local.properties` must point `sdk.dir` to the SDK.

```
./gradlew check                 # 60+ unit tests + Android lint
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest --tests "*SimulationTest*"   # walks the app on the JVM, screenshots in app/build/simulation/
```

No meter or DXF at hand? Tap **"Try a sample plan with the demo meter"** on the start screen.

Optional check against a real plan (never committed):
`DXF_SAMPLE="path/to/plan.dxf" ./gradlew :core:dxf:test --tests "*RealSample*"`

## Why

Apps like ZHouse pair with Bluetooth laser meters but only draw new rooms from scratch. Surveyors and designers who already have a DXF (*Lageplan*, floor plan) need to **verify and refine** it on site.

## Highlights (planned)

- Reads DXF R12–R2018, including UTM-referenced site plans and "exploded" dimensions
- Select an existing dimension, or any two points with a **snapping rubber-band preview** and axis locks
- Bluetooth laser and tape readings land on the selected distance automatically
- Manual entry for wall thickness and anything the laser can't reach
- Polygon areas (with diagonal prompts), auto-connected point distances
- Least-squares adjustment of the drawing to the measurements
- Export: DXF with a separate measurement layer, CSV/PDF report

## Docs

| Doc | Contents |
|-----|----------|
| [docs/PRD.md](docs/PRD.md) | Requirements (F-/N- IDs) |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Stack, modules, data model, flows |
| [docs/DXF_SPEC.md](docs/DXF_SPEC.md) | DXF parsing, dimension detection, writing |
| [docs/BLE_PROTOCOL.md](docs/BLE_PROTOCOL.md) | Laser meter Bluetooth protocol |
| [docs/ZHOUSE_STUDY.md](docs/ZHOUSE_STUDY.md) | What we learned from ZHouse |
| [docs/DESIGN.md](docs/DESIGN.md) | Visual, interaction and motion direction |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Milestones and field-test checklist |
| [docs/DECISIONS.md](docs/DECISIONS.md) | Decisions and gotchas log |
| [docs/FEATURE_SCAN.md](docs/FEATURE_SCAN.md) | Similar apps and open-source projects: what we take |
| [docs/REVIEW_2026-12-12.md](docs/REVIEW_2026-12-12.md) | Code + design review and simulated walkthrough |
| [CLAUDE.md](CLAUDE.md) | Agent rules and the plan → test → implement → review → verify → remember → improve loop |

## Dev tooling

Claude Code plugins are enabled per project in `.claude/settings.json`: `ecc`, `android-skills`, `ponytail`, `rea`. Trust the folder when Claude Code asks, and the marketplaces install on the next session.
