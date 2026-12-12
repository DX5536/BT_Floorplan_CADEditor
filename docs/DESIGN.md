# DESIGN.md — Visual and Interaction Direction

> **Maturity: L0 (greenfield).** No design system exists yet. Every token value below is **provisional**. It's a sensible starting point, to be checked on a real phone in real sunlight before it's frozen. The tokens live in `app/ui/theme/` once code exists. Change them there and here together.

## 1. Personality

**A precise instrument, not a toy.** Think surveyor's field book with a calm, technical tone. The drawing is the hero; the chrome gets out of the way. Colour carries *meaning* (measurement state), never decoration.

Context that drives every decision:

- **Sunlight:** high contrast, no thin grey-on-white, no colour-only signals.
- **One hand + gloves:** primary actions in the bottom thumb zone, targets ≥ 56 dp, no long-press-only actions.
- **Eyes on the wall, not the phone:** haptics and sound confirm every reading. The guided queue can speak.

## 2. Themes

**Look (chosen 2026-12-13, `design-demos/direction-approved.md`): "Instrument".** The app frames the plan like the display of a measuring instrument: a header with the plan name and a one-line mono status ("6/13 measured · ±10 mm"), the plan as a rounded card (14 dp, hairline edge) inside the chrome, an ink pill for the meter, a segmented mode bar, a large mono readout with the unit at half size, and three filled 56 dp keys with the signal colour only on Shoot. Light themes use drafting colours (paper `#FBFBF8`, ink `#13233B`, survey blue `#1F5FAF`); Night is graphite `#141619` with a blue signal `#6EA8FE`.

| Theme | Use | Canvas | Lines |
|-------|-----|--------|-------|
| **Paper** (default light) | Indoors | `#FAFAF7` warm white | Layer colours darkened for white (ACI 7 → `#1A1A1A`) |
| **Sun** (high contrast) | Outdoors | `#FFFFFF` | Every line ≥ 1.5 dp, black; layer colour shown only as a 3 dp tick at segment midpoints; text weight +1 |
| **Night** (dark) | Cellars, evenings | `#22262B` card in `#141619` chrome | AutoCAD-like ACI palette on dark |

The theme switch is in the top bar, one tap. "Sun" can switch on automatically from the ambient light sensor (> 10 000 lux), with a manual override.

## 3. Colour tokens (provisional)

Semantic first. Brand hue is a restrained **survey blue**.

| Token | Paper | Night | Meaning |
|-------|-------|-------|---------|
| `primary` | `#1F5FAF` | `#6EA8FE` | Shoot, links, switches |
| `onPrimary` | `#FFFFFF` | `#06152B` | |
| `secondaryContainer` | `#13233B` ink | `#1F3556` deep blue | Selected mode, meter chip, selected chips and segments |
| `onSurface` | `#13233B` | `#F2F3F4` | Text |
| `surface` | `#FBFBF8` | `#141619` | Chrome: header, sheet, mode bar |
| `surfaceContainerHigh` | `#E6E9ED` | `#24272B` | Keypad and Skip keys |
| `outline` | `#5B6676` | `#8B929C` | |
| `outlineVariant` | `#C9CED6` | `#3A3F45` | Hairline edge of the plan card |
| `slot-unmeasured` | `#6B7280` dashed | `#9AA0A6` dashed | Slot exists, no reading |
| `slot-active` | `#1F5FAF` + 4 dp halo | `#8AB4F8` | Waiting for the device |
| `slot-ok` | `#1B7F3B` | `#6DD58C` | \|Δ\| ≤ tolerance |
| `slot-warn` | `#B26A00` | `#FFB74D` | tolerance < \|Δ\| ≤ 3 × tolerance |
| `slot-conflict` | `#B3261E` | `#F2B8B5` | \|Δ\| > 3 × tolerance or conflicting readings |
| `computed` | `#7A4FB3` dotted | `#CFBCFF` | Auto-connect / derived values |
| `snap` | `#E8590C` | `#FF9E5E` | Snap glyphs and preview line, the only orange on screen |

**Never colour alone.** Each state also has a glyph: ○ unmeasured, ◉ active, ✓ ok, ! warn, ✕ conflict, ƒ computed. Contrast target: ≥ 4.5:1 text, ≥ 3:1 graphics (WCAG 2.1). Validate with an audit pass once the tokens are in code.

## 4. Typography

- UI: **Inter Tight** (variable, bundled in `res/font`, OFL), titles SemiBold. Bundled so the look doesn't change with the phone's system font.
- Numbers that are read off (readouts, Δ, list lengths, the header status): **JetBrains Mono** (variable, bundled, OFL) with tabular figures, so digits don't jump while values stream in.
- Drawing text: map DXF styles to bundled **Open Sans / Open Sans Condensed** (they match the sample files), with Roboto Condensed as fallback.

| Role | Size / line | Weight |
|------|-------------|--------|
| Live reading (bottom sheet) | 46 / 50 sp mono, unit 22 sp | 700 |
| Slot label on canvas | 12 / 14 sp | 500 + 2 dp halo in the surface colour |
| Body | 16 / 24 sp | 400 |
| Caption (Δ, source) | 12 / 16 sp | 500 |

## 5. Spacing, shape, elevation

4 dp base grid: 4 · 8 · 12 · 16 · 24 · 32. Radius: 8 (chips), 16 (sheets), full (FAB). Elevation is used only for the bottom sheet and floating loupe. The canvas is flat.

## 6. Layout: the Plan screen (primary)

```
┌───────────────────────────────────────┐
│ ◀ Project name      ☀  ⧉ layers  ⋮    │  top bar, 56 dp, minimal
│                                       │
│                                       │
│          PLAN CANVAS (full bleed)     │
│                ◉───── 10,584 ──○      │
│                                       │
│   [loupe ⊕ follows finger, offset ↑]  │
│                                       │
│ ┌ device chip: ● A-100  87%  ⟳ ┐      │  status, top-left of the sheet
├───────────────────────────────────────┤
│  Wohnhaus N-wall      Δ +0,012 ✓      │  bottom sheet (peek 120 dp)
│  10,596 m  LASER                      │  live reading, mono 40 sp
│  [ Keypad ]  [ Tape ]  [ Skip ▸ ]     │  56 dp buttons, thumb zone
└───────────────────────────────────────┘
   Mode rail (bottom): Select · 2-Point · Polygon · Auto-connect · Room
```

- **Mode rail** = M3 `NavigationBar`-style segmented control at the very bottom, for one-handed reach.
- **Bottom sheet** has three heights: peek (active slot + live value), half (measurement list), full (list + filters).
- **Loupe**: 120 dp circle, 2.5× zoom, shown 96 dp above the finger while placing points, with the snap glyph inside.

Secondary screens: Projects (list + "Open DXF"), Device (scan/pair, battery, firmware), Measurement detail (readings history, photo, note), Export (options + preview), Settings (units, decimal separator, tolerances, layer-role mapping).

## 7. Interaction rules

1. Tap on a slot selects it (active). Tap on empty canvas deselects it.
2. In 2-Point mode: drag from the first point to the second, or tap the first point and then tap the second. Both work.
3. Axis lock shows as a glyph next to the preview line (⟂ ∥ ↔ ↕). A second finger tap toggles the lock off.
4. Device reading with no active slot goes to the inbox, with a badge on the sheet handle.
5. Undo is always one tap away (top bar), with a snackbar "Reading removed · Undo".
6. Destructive actions (delete slot with readings) need confirmation; everything else is undoable.

## 8. Motion (from the `/animate` pass)

Personality is calm and decisive. Use `ease-out` curves only: no bounce, no elastic.

| Moment | Motion | Duration / easing | Purpose |
|--------|--------|-------------------|---------|
| **Hero: reading lands** | Value counts up in the sheet (mono digits roll, ≤ 4 frames per digit). At the same time, a 2 dp pulse travels along the slot line from point A to B, and the slot colour cross-fades unmeasured → ok/warn/conflict. Haptic `CONFIRM`, short tick sound. | 320 ms, `EaseOutQuint (0.22,1,0.36,1)` | Ties the number on the device to the line on the plan |
| Snap acquired | Snap glyph scales 0.6 → 1.0, preview line jumps to the snapped point. Haptic `CLOCK_TICK`. | 90 ms, `EaseOutQuart` | Tells the user it locked without looking closely |
| Axis lock engaged | Lock glyph fades in, preview line colour → `snap` | 120 ms | |
| Slot selected | Halo grows 0 → 4 dp, list row scrolls into view | 180 ms `EaseOutQuart` | |
| Polygon close | Fill fades 0 → 12% alpha, area label rises 8 dp + fades in | 240 ms | Area appears as a result |
| Auto-connect | Computed lines draw in sequence (path-trim 0 → 1), staggered 40 ms, max 600 ms total | `EaseOutExpo` | Shows the derived relationships |
| Conflict | Row shakes ±4 dp ×2 (exception to the no-bounce rule, error only). Haptic `REJECT`. | 200 ms | |
| Sheet / dialogs | M3 standard container transform | 250 in / 190 out | |
| Device connecting | Chip dot pulses opacity 0.4 ↔ 1 | 1 s loop, stops when ready | Status visibility |

Rules:

- Animate only `graphicsLayer` (translation, scale, alpha) and canvas overlay values. Never relayout the base drawing.
- Exits are about 75% of the enter duration.
- Respect the system **"Remove animations"** setting (`Settings.Global.ANIMATOR_DURATION_SCALE == 0`): show the final state instantly and keep haptics and sound.
- Nothing blocks input. A new reading during an animation snaps the old one to its end state.

## 9. Accessibility

- TalkBack: every slot is a semantics node ("Distance, Wohnhaus north wall, drawn 10.584 m, measured 10.596 m, within tolerance"). Spoken guided queue (F-30) uses TTS.
- Font scale up to 200% in sheets and lists. The canvas labels have their own zoom.
- All gestures have button alternatives (zoom ±, fit, undo).

## 10. Open design questions

- App name and brand mark (working title: *BT Floorplan CAD Editor*).
- Does "Sun" theme need a yellow-on-black variant for very bright snow or sand conditions?
- Validate the 56 dp targets with winter gloves.
