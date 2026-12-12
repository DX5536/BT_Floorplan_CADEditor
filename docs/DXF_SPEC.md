# DXF Handling Spec

Reference files (client data, **not committed**; keep them outside the repo):

- `Z:\GraphicDesign_ClientsWorks\01_AsiaHaus\AmMoore19D_BauPlanCAD\AmMoore19D_Lageplan_A4_Ver7.dxf` (full plan with dimensions)
- `…\AmMoore19D_Lageplan_A4_Ver7_LaBan.dxf` (same plan with dimensions, angles and north arrow removed; the "LaBan" / compass variant)

For automated tests, build **synthetic fixtures** with the same structure under `core/dxf/src/test/resources/` (see §6).

## 1. What the sample files look like (analysed 2026-12-12 with ezdxf)

| Property | Value | Consequence for the app |
|----------|-------|-------------------------|
| Version | `AC1024` (R2010), ASCII, written by **ezdxf** | The parser must support R2000+ group codes (100 subclass markers, handles, 330 owners). |
| `$INSUNITS` | `6` = metres | Show values in m with 3 decimals; internal unit = metre. |
| `$DWGCODEPAGE` | `ANSI_1252`, but the text holds umlauts (`Tür`, `Gebäude`, `Mülltonnetor`) | Decode as **UTF-8 first, fall back to CP1252** per string. R2007+ files are UTF-8 by spec. |
| Coordinates | X ≈ 547 903…547 923, Y ≈ 5 809 811…5 809 860 (**ETRS89 / UTM zone 32N**, EPSG:25832) | Doubles everywhere. Render with a local origin offset (N-02). Keep the real coordinates on export. |
| Extents | ≈ 19.6 m × 49.4 m | |
| `$EXTMIN/$EXTMAX` | Unset (±1e20) | Compute extents ourselves. |
| Paper | `$LIMMAX` 420 × 297 (A3 limits, A4 plot) | Not needed on the phone. |
| Text styles | OpenSans / OpenSansCondensed / Liberation families | Map to bundled fonts; fall back to Roboto Condensed. |

### Entity census (Ver7)

| Type | Count | Main layers |
|------|-------|-------------|
| LWPOLYLINE | 403 | `BEMASSUNG` 289 (all **2-vertex**), `ZAUN_PFOSTEN` 29, `TUEREN` 26, `GARTENHAUS` 9, `BAEUME` 9, … |
| TEXT | 210 | `BEMASSUNG` 158 (numeric values), `TEXT` 43 (labels), `WINKEL` 5, `NORDEN` 4 |
| CIRCLE | 14 | `BAEUME` (trees), `BRUNNEN` (well), `PUNKT` |
| ARC | 5 | `WINKEL` (angle markers) |
| DIMENSION | **0** | Dimensions are exploded. See §3. |

The LaBan variant has the same geometry **without** `BEMASSUNG`, `WINKEL`, `NORDEN`, `HILFSLINIE`, and its door labels lack the widths (`Tür` instead of `Tür 0,795`).

### Layer semantics (German → meaning)

`GRENZE` boundary · `ZAUN`/`ZAUN_HOLZ`/`ZAUN_PFOSTEN` fence/posts · `TOR` gate · `GEBAEUDE` building · `NEBENGEBAEUDE` outbuilding/carport · `NICHT_GEMESSEN` not measured (dashed) · `TUEREN` doors · `STUFEN` steps · `ZUFAHRT` driveway · `BEETE` beds · `BAEUME` trees · `GARTENHAUS` garden shed · `KLETTERGERUEST` climbing frame · `HOLZBALKEN` timber beam · `BANK` bench · `BRUNNEN` well · `HILFSLINIE` construction line · `WINKEL` angle · `BEMASSUNG` dimensions · `NORDEN` north · `WAND_INNEN` inner wall · `PUNKT` survey point (cross marker) · `MOEBEL` furniture.

The app ships a **layer-role table** that maps known names (German and English) to roles: `DIMENSION`, `BOUNDARY`, `BUILDING`, `WALL`, `ANNOTATION`, `NORTH`, `POINT`, `OTHER`. Users can override the mapping per project.

## 2. Supported entities

| Entity | Read | Render | Snap points | Write |
|--------|------|--------|-------------|-------|
| LINE | ✔ | ✔ | ends, mid | ✔ |
| LWPOLYLINE / POLYLINE (2D) incl. bulges | ✔ | ✔ | vertices, segment mids, arc centres | ✔ |
| CIRCLE / ARC | ✔ | ✔ | centre, quadrants, ends | ✔ |
| ELLIPSE, SPLINE | ✔ | ✔ (tessellated) | ends | – |
| TEXT / MTEXT | ✔ | ✔ (MTEXT formatting codes stripped) | insert | ✔ |
| DIMENSION (linear, aligned, angular) | ✔ | ✔ via its `*D` block, else synthesised | def points | ✔ (new layer) |
| INSERT (blocks, nested, scaled/rotated) | ✔ | ✔ | block geometry transformed | – |
| HATCH, IMAGE, 3D entities | skip (count shown as "not displayed") | – | – | preserved verbatim |

Intersections between line-like segments are computed lazily, only inside the viewport, for snapping.

## 3. Detecting dimensions (F-03)

### 3.1 Native `DIMENSION`
Use the definition points (13/14 for linear and aligned) plus the measurement (group 42). A text override (group 1) wins for display; `<>` means "use measured".

### 3.2 Exploded dimensions (the sample files)
Pattern found in Ver7: each dimension is a **2-vertex LWPOLYLINE** (the dimension line) and a **TEXT** with `halign=1, valign=1` (centre/bottom), height 0.2, inserted about **0.04 m** perpendicular from the line midpoint, rotation equal to the line angle.

```
P (547903.040, 5809853.904) → (547904.615, 5809853.904)   length 1.575
T "1,575" at (547903.828, 5809853.944) rot 0°
```

The extra 2-vertex polylines (289 − 158 = 131) are extension lines and leaders.

**Pairing algorithm**

1. Candidate texts: layer role = `DIMENSION` (or any layer if "aggressive" is on), matching `^\s*(\d+[.,]\d+)\s*(\(.*\))?\s*$`.
2. For each text, search segments whose midpoint is within `max(3 × textHeight, 0.15 m)` and whose direction is within 5° of the text rotation (mod 180°).
3. Score = distance(text, midpoint) + λ·|parsed − segmentLength|. Take the best. Each segment is used once (Hungarian or greedy by score).
4. Parse the value: comma or dot decimal. Parenthesised extras such as `3,245 (Plan 3,210)` are kept as `note`, and the *first* number is the annotated value.
5. The result is a `MeasurementSlot(a, b, drawnLength = |b−a|, annotatedValue, sourceEntities = [polyHandle, textHandle])`.
6. A slot where annotatedValue ≠ drawnLength by more than 2 mm is flagged *"annotation differs from drawing"*. The sample has several (`4,267 (Plan 4,077)`).
7. The dimension line is usually **offset** from the real geometry. Project its endpoints onto nearby entity vertices (search perpendicular to the dimension, ≤ 2 m) to find the **measured feature points**. If that fails, the slot stays attached to the dimension line itself.

### 3.3 Text labels with embedded values
Labels like `Tür 1,70 (0,855 + 0,845)` or `Haupteingang 1,333` on `TEXT` are parsed as *opening widths*. They're attached to the nearest `TUEREN` segment as optional slots.

## 4. Writing (F-13, N-07)

Strategy: **patch the original file, don't re-serialise it.**

1. Keep the original byte stream. Parse it into a tag list with source offsets.
2. Append new entities (on new layers `MESS_ERGEBNIS`, `MESS_DELTA`, `MESS_FOTO`) before `ENDSEC` of `ENTITIES`, and add their `LAYER` table records.
3. Geometry corrections (F-20/F-21) go to **copies** on layer `MESS_KORRIGIERT` by default. The "replace in place" option rewrites only the coordinate groups of the affected handles.
4. Allocate new handles from `$HANDSEED`, then update `$HANDSEED`.
5. Write UTF-8 for AC1021+, CP1252 for older versions.
6. Never overwrite: output `<name>_measured_<yyyyMMdd-HHmm>.dxf`.

Validation: re-open the export with our own parser (unit test), and in CI with `ezdxf audit` (Python, dev-only).

## 5. Units and numbers

- Internal: metres, `Double`.
- Display: locale-aware (`1,575 m` in de-DE, `1.575 m` in en). The user can switch to cm or mm.
- Input parser accepts `,` and `.`, unit suffixes, `+ − × ÷` and parentheses.

## 6. Test fixtures to create

| Fixture | Purpose |
|---------|---------|
| `exploded_dims_utm.dxf` | 10 dimension pairs at UTM offsets, incl. `(Plan x)` notes and a mismatch |
| `native_dims.dxf` | Linear, aligned and angular `DIMENSION` with blocks |
| `umlauts_cp1252.dxf` / `umlauts_utf8.dxf` | Encoding fallback |
| `blocks_nested.dxf` | INSERT transforms |
| `bulge_polyline.dxf` | Arc segments |
| `roundtrip.dxf` | Export → reimport equality (N-07) |

Generate them with a small Python/ezdxf script in `tools/fixtures/` (dev-only).
