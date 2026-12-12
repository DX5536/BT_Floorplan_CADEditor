# CLAUDE.md — Agent instructions for this repo

Android app (Kotlin, Jetpack Compose) that opens existing DXF site/floor plans and refines them with readings from a Bluetooth laser distance meter, tape, or manual entry.

**Read first:** [docs/PRD.md](docs/PRD.md) → [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) → whichever spec the task touches ([DXF_SPEC](docs/DXF_SPEC.md), [BLE_PROTOCOL](docs/BLE_PROTOCOL.md), [DESIGN](docs/DESIGN.md), [ZHOUSE_STUDY](docs/ZHOUSE_STUDY.md)). Progress and milestones: [docs/ROADMAP.md](docs/ROADMAP.md).

## Hard rules

1. **Never push.** Commit only when the user asks; the user reviews in GitKraken first. Work on `develop` or a feature branch, never `main`.
   After every change to files, end the reply with a ready-to-paste commit message for it (Conventional Commits, requirement IDs, see Conventions) so the user can commit in GitKraken.
2. **Never commit client data**: no DXF/DWG/PDF from `Z:\GraphicDesign_ClientsWorks\…`, no device captures with serial numbers. Use synthetic fixtures (DXF_SPEC §6).
3. **Never commit decompiled third-party code** (ZHouse). Only our own protocol notes in `docs/`.
4. The source DXF is read-only. Exports always go to a new file.
5. Coordinates are `Double` in world space. Never pass UTM-sized floats to the GPU (subtract `localOrigin`).
6. Every BLE frame is persisted before UI handling (N-06).
7. Reference requirement IDs (`F-xx`, `N-xx`) in tests and commit messages.

## Workflow

Run this loop for every feature or milestone. The skills below come from plugins enabled in [.claude/settings.json](.claude/settings.json) (ECC, android-skills, ponytail, rea). Load the named skill at each step.

| Step | What | Skills / commands |
|------|------|-------------------|
| **1. Plan** | Restate the requirement IDs. List files and modules touched and the acceptance test. Pick the laziest design that meets the PRD. | ECC `/plan` (or `plan-prd`, `plan-orchestrate`); `ponytail`; android-skills `android-dev`, `modularization` |
| **2. Test** | Write the failing test first (pure-JVM modules: JUnit 5; UI: Compose tests). | ECC `tdd-workflow`, `kotlin-testing`; android-skills `android-testing` |
| **3. Implement** | Smallest change to green, then refactor. | android-skills `compose`, `kotlin-coroutines`, `kotlin-flows`, `android-data-layer`, `datastore`; ECC `kotlin-patterns`, `android-clean-architecture` |
| **4. Review** | Self-review the diff for correctness and over-engineering. | ECC `/kotlin-review` or `/code-review`; `ponytail-review`; built-in `/code-review` |
| **5. Verify** | `./gradlew check`, plus the milestone checklist in ROADMAP on a real device. UI changes: screenshot or preview. | ECC `verification-loop`; android-skills `android-debugging`; `ponytail-audit` for preview/audit |
| **6. Remember** | Record decisions and gotchas (DXF quirks, device quirks) in `docs/DECISIONS.md` (create on first entry) and in project memory. | ECC `learn`, `continuous-learning-v2` |
| **7. Improve** | Note the debt you saw and what to simplify next; update ROADMAP. | `ponytail-debt`, `ponytail-gain`; ECC `learn-eval` |

Reverse engineering (only when the BLE protocol needs more detail): the `rea` plugin's `reverse-engineer-anything` skill. Findings go to `docs/BLE_PROTOCOL.md`.

## Commands (once the Gradle project exists)

```
./gradlew check                 # unit tests + lint for all modules
./gradlew :core:dxf:test        # fast loop for parser work
./gradlew :app:installDebug
```

## Conventions

- Kotlin official style. No wildcard imports. Explicit API mode in `:core:*`.
- Units: metres internally. Format only at the UI edge (locale-aware decimal comma).
- Names in code are English. DXF layer names stay as-is (often German).
- Commit messages: Conventional Commits (`feat(dxf): detect exploded dimensions (F-03)`).
