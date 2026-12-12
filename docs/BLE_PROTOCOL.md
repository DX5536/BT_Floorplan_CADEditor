# Bluetooth Laser Meter Protocol

> Status: **candidate GATT profiles known, A-100 frame format still unknown.** ZHouse 26.11.23, pulled from the user's phone, gave the UUIDs and some command bytes (§2.2). The method code is still encrypted, so which profile the A-100 uses and how its readings are encoded need a capture (§3). The app already tries every profile and has a "Learn device" raw view, so the capture can be done *inside our app* as well.

Each fact is marked **[C] confirmed**, **[I] inferred**, or **[?] unknown / to verify**.

## 1. Why static analysis stopped

- **[C]** The APKPure file in `Downloads` is **truncated**: about 67.7 MB is missing at the start, and 33 ZIP entries are unreadable (including `libil2cpp.so`, `libZHX.so`, `libcontrol.so`).
- **[C]** ZHouse's Java code is packed with **Tencent Legu 4.6.2.2**. The visible `classes*.dex` are only a loader, and the real code is encrypted in `assets/`. All Bluetooth logic is in the encrypted part.
- Getting past the packer would mean reverse-engineering the packer's native crypto. That isn't worth it; a Bluetooth traffic capture (§3) is faster and more reliable.

## 2. What we know about how ZHouse talks to meters

| Fact | Status |
|------|--------|
| Uses **BLE** (manifest requires `bluetooth_le`; scan needs location on older Android). No sign of Classic SPP. | [C] / [I] |
| Bluetooth layer classes: `…util.bluetooth.ACSUtilityService`, `BleScanHistoryActivity`, `SndwayCheckActivity`. "ACSUtility" looks like the helper SDK of a generic BLE-UART module. | [C] names / [I] meaning |
| The drawing UI (Unity) calls into Java: `ConnectBluetooth`, `getDistance`, `getResult`, `closeBluetooth`, `cancelSearchDevice`, and for **two-head meters** `ConnectDoubleblue`, `StartDoubleDistance`, `EndDoubleDistance`, `getDoubleResult`. | [C] |
| Distances are passed to the UI **in metres** (`MeterToMillimeter` converts on the Unity side). | [I] strong |
| Device modes: `SingleEnd` / `DoubleEnd`. Units: mm / inch. | [C] |
| Readings carry a **type attribute**. Non-length readings (angle etc.) aren't forwarded to the drawing. | [C] (app string) |
| The app can **trigger a shot remotely** for at least some meters. | [C] (app string) |
| Supported brands named in the app: **Leica DISTO, SNDWAY, Tacklife, POPOMAN**, generic "two-way" meters. ZHENBING/A-100 isn't named in any readable file. | [C] |
| Licences are tied to the connected meter (activation by device). | [C] |

### 2.1 Leica DISTO command set (shipped in ZHouse as `leica_commands.json`) [C]

ASCII commands written to the meter:

| Cmd | Meaning |
|-----|---------|
| `g` | Measure (single shot) |
| `o` / `p` | Laser on / laser off and clear |
| `t` / `s` | Start / stop tracking (continuous) |
| `getBrand`, `getID`, `getSerial`, `getSoftwareVersion` | Identification |
| `raiseEvent <n>` | Simulate a key press (100, 200, 300, 10) |

The command file also lists error codes, e.g. 255 = signal too weak, 257 = too much background light. This is enough to support DISTO meters as a second device family. Their GATT UUIDs still need capturing.

### 2.2 Full APK 26.11.23 (adb pull, 2026-12-12)

- **[C]** No longer Legu. A dpt-shell-style packer: class and method *names* and all string constants are readable, but method bodies are encrypted per method (`assets/OoooooOooo`).
- **[C]** BLE code: `com.zbj.zhouse.util.bluetooth.ACSUtilityService`, an Android Service with its own `BluetoothGattCallback`. It uses `setCharacteristicNotification`, CCCD writes and `writeCharacteristic`. A helper class has 6 timer tasks with byte buffers, which points to fragment reassembly with timeouts.
- **[I, strong]** UUIDs in the same dex, i.e. ZHouse is a *generic BLE-serial client* that tries several module layouts:

| Profile | Service | Notify (likely) | Write (likely) |
|---------|---------|-----------------|----------------|
| HM-10 style | `0000ffe0-…` | `ffe1` | `ffe1` / `ffe2` |
| FFF0 module | `0000fff0-…` | `fff1` (`fff7`) | `fff2` |
| FFB0 module | `0000ffb0-…` | `ffb2`? | `ffb1`? |
| FF10 module | `0000ff10-…` | `ff12`? | `ff11`? |
| Dialog SPS | `0783b03e-8535-b5a0-7140-a304d2495cb7` | `…cb8` | `…cba` |
| (unknown) | `0000cbb1-…`, `0000cbbb-…` | ? | ? |
| Leica DISTO (own SDK) | `3ab10100-f831-4395-b29d-570977d5bf94` | `3ab10101` (unverified) | `3ab10109` (unverified), cmd `g` |

- **[C bytes / I meaning]** Binary commands in the app: `AA 00 01 CA 00 01 00 00 CC` and `AA 00 01 CA 00 01 00 01 CD` (last byte = sum of the bytes after `AA`, mod 256; probably an on/off or mode switch), and `AA 55 83 00 0D 71` (last byte = XOR of the bytes before it).
- **[C]** Device name string: "Thinrad DistanceMeter". Still no "ZHENBING" anywhere. The approved-meter list comes from ZHouse's server (by name and MAC address), not from the APK.
- **[C]** No reading format strings (`%.3f`, `m\r\n`) in ZHouse's own code. Native libraries contain nothing BLE-related.

**What our app does with this** (`core/measure/.../device/Frames.kt`, `app/.../device/BleLaserDevice.kt`):
- Scans without a name filter, then matches the advertised or discovered services against `BleProfiles.all`.
- If nothing matches, it falls back to "learn" mode and subscribes to every notify characteristic.
- Reassembles fragments (newline or 120 ms gap), then parses with `GenericAsciiParser`.
- Shows every raw notification in hex and ASCII on the device screen, with buttons to send the `AA…` commands and `g`.

### 2.3 Other brands (open-source notes, see FEATURE_SCAN.md)

- **[I] Leica DISTO:** distance characteristic `3ab10101-…` notifies a 4-byte little-endian float32 in metres; `3ab10102-…` is the display unit (1 byte); `3ab10109-…` takes ASCII commands. Source: FablabPPR/leica-disto-transfer (no licence: facts only). Parsed by `LeicaDistoParser`.
- **[I] Bosch GLM C (50C and similar):** characteristic `02a6c0d1-0451-4000-b000-fb3210111989` for notify and write. Write `C0 55 02 01 00 1A` once to get measurement indications. A result is `C0 55 10 06 …` with float32 LE metres at byte 7. Source: ketan/Bosch-GLM50C-Rangefinder (BSD-3), re-implemented in `BoschGlmParser`. The service UUID `02a6c0d0-…` is inferred, so the profile also matches by characteristic.
- **[I] Bosch GLM 100 C ("MT" protocol):** service `00005301-0000-0041-5253-534F46540000`, TX `00004301-…`, RX `00004302-…`, CRC-8 (init 0xAA, poly 0xA6). Not implemented.
- Binary profiles bypass the newline assembler: each notification is one frame.

## 3. Capture procedure for the ZHENBING A-100 (do before M3)

**Option 0: our own app.** Device screen → Scan → connect → watch "Learn device: raw notifications" while pressing measure on the meter. Note the profile name shown after "Connected". If frames appear but no reading lands, the parser needs a device-specific `FrameParser`.

**Option A: HCI snoop log (best, shows what ZHouse actually does)**
1. Phone → Developer options → **Enable Bluetooth HCI snoop log** → toggle Bluetooth off and on.
2. Open ZHouse, connect the A-100, then take readings in this order: **laser ×3**, **tape ×3** (if the tape sends anything), **angle**, **press "Measure" in the app** (remote trigger), change units on the device, then disconnect.
3. Write down the exact values shown on the device display for each shot.
4. `adb bugreport bugreport.zip` → extract `FS/data/misc/bluetooth/logs/btsnoop_hci.log`.
5. Open it in Wireshark, filter `btatt`. Record: advertised name, service and characteristic UUIDs, CCCD write, MTU exchange, each notification (hex), and each write from the phone (hex).

**Option B: nRF Connect (no ZHouse needed)**
1. Scan, connect to the meter, list services.
2. Enable notify on every characteristic and take the same shot sequence.
3. Try writing `g`, `0x01`, etc. to writable characteristics to find the remote trigger.

Store raw captures **outside the repo** (they can contain the serial number). Copy only anonymised frames into `device/src/test/resources/frames/a100_*.hex` as parser fixtures.

## 4. Template to fill in after capture

| Item | A-100 value |
|------|-------------|
| Advertised name / prefix | [?] |
| Service UUID | [?] (common for cheap modules: `0000FFE0-…`, `0000FFF0-…`, or Nordic UART `6E400001-…`; unverified guess) |
| Notify characteristic | [?] |
| Write characteristic | [?] |
| MTU | [?] |
| Frame format | [?] (ASCII like `1.234m\r\n` or binary with header and checksum) |
| Laser vs tape vs angle marker | [?] |
| Remote-trigger command | [?] |
| Battery | [?] |
| Unit switch | [?] |

## 5. App design that doesn't wait for the answer

- `LaserDevice` interface + one `FrameParser` per family (`ZhenbingParser`, `DistoParser`, `GenericAsciiParser`). The family is chosen by advertised name or service UUID. See [ARCHITECTURE.md](ARCHITECTURE.md) §5.
- **GenericAsciiParser** (fallback): find the first decimal number with an optional unit (`m`, `mm`, `ft`, `in`) in a notification and convert to metres. Readings without a unit are flagged for the user to confirm.
- **"Learn device" screen** (dev/power-user): shows raw hex and ASCII for every notification, so a new meter can be mapped on site.
- Persist `rawFrameHex` with every reading (N-06). That lets us re-parse old readings if the parser improves.
