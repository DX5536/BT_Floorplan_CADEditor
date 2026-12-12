# Polish log

## Directions draft (directions.html), round 1
1. Fonts fell back to a serif offline: added system fallbacks so each direction shows its real character.
2. A's subtitle was cut off: shortened to "3/22 done".
3. C's conflict chip on the plan cut off "Δ+11,064": widened.
Also: A's area fill was too faint; raised to 18 %.

## Built app (Robolectric screenshots 04, 10, 11, 13), round 1
1. Settings sliders: the empty part of the track was drawn in ink and looked full. Set the inactive track to `surfaceVariant`.
2. Sunlight: the white plan card had no edge against the paper chrome. Added a 1 dp `outlineVariant` hairline.
3. Readout: "m" was as big as the digits. Unit is now 22 sp.
Also: the Night canvas was too close to the chrome; lifted from `#1C1F23` to `#22262B`.

## Round 2
Read the same screenshots again; nothing left worth a change at this size. Not seen yet: the real phone (it was not connected), dialogs, the Layers sheet and the Laser meter screen in the new type.

## On the phone (Galaxy, 1440×3120), round 3
1. Keys cut off at the bottom: sheet peek 176 → 196 dp.
2. Keypad title showed "S67 diagonal 1–4": now the same name as the sheet.
3. Night: selected chips were graphite on graphite. Selection colour is now deep blue `#1F3556`.
Checked: plan screen in Blueprint and Night, Layers, keypad, Laser meter. Theme restored to Blueprint.
