package dev.btcad.measure.device

import dev.btcad.measure.LengthUnit
import dev.btcad.measure.ReadingSource

public object Hex {
    public fun of(b: ByteArray): String = b.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}

/**
 * BLE notifications arrive in MTU-sized fragments. Join them; a frame ends at CR/LF or after [gapMillis] of
 * silence (ZHouse keeps per-device byte buffers with timers for the same reason, see BLE_PROTOCOL.md).
 */
public class FrameAssembler(private val gapMillis: Long = 120) {
    private val buf = java.io.ByteArrayOutputStream()
    private var lastAt = 0L

    public fun feed(bytes: ByteArray, nowMillis: Long): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        if (buf.size() > 0 && nowMillis - lastAt > gapMillis) out += take()
        lastAt = nowMillis
        for (b in bytes) {
            if (b == '\n'.code.toByte() || b == '\r'.code.toByte()) {
                if (buf.size() > 0) out += take()
            } else {
                buf.write(b.toInt())
            }
        }
        return out
    }

    public fun flushIfIdle(nowMillis: Long): List<ByteArray> =
        if (buf.size() > 0 && nowMillis - lastAt >= gapMillis) listOf(take()) else emptyList()

    private fun take(): ByteArray = buf.toByteArray().also { buf.reset() }
}

/** Decodes one assembled frame. One implementation per device family (BLE_PROTOCOL.md §5). */
public fun interface FrameParser {
    public fun parse(frame: ByteArray): DeviceReading?
}

/**
 * Fallback for cheap BLE-serial meters that send text: first decimal number + optional unit.
 * "TAPE"/"ANG"/"°" markers set source/kind. Readings without a unit are flagged for confirmation.
 */
public class GenericAsciiParser(private val defaultUnit: LengthUnit = LengthUnit.M) : FrameParser {
    private val number = Regex("""(\d+(?:[.,]\d+)?)\s*(mm|cm|m|ft|in|°|deg)?""", RegexOption.IGNORE_CASE)

    override fun parse(frame: ByteArray): DeviceReading? {
        val text = String(frame, Charsets.ISO_8859_1).trim()
        if (text.isEmpty() || text.any { it.code < 0x09 }) return null // binary frame: not for this parser
        val m = number.find(text) ?: return null
        val v = m.groupValues[1].replace(',', '.').toDouble()
        val unit = m.groupValues[2].lowercase()
        val upper = text.uppercase()
        val raw = Hex.of(frame)
        // 0xB0 is "°" in Latin-1 and the second byte of UTF-8 "°" (C2 B0), so it catches both
        if (unit == "°" || unit == "deg" || upper.startsWith("ANG") || 0xB0.toByte() in frame) {
            return DeviceReading(DeviceValueKind.ANGLE, v, ReadingSource.LASER, raw)
        }
        val source = if ("TAPE" in upper) ReadingSource.TAPE else ReadingSource.LASER
        val lu = LengthUnit.of(unit)
        return DeviceReading(DeviceValueKind.LENGTH, v * (lu ?: defaultUnit).metres, source, raw, needsConfirmation = lu == null)
    }
}

private fun f32le(b: ByteArray, at: Int): Double =
    java.nio.ByteBuffer.wrap(b, at, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).float.toDouble()

/**
 * Leica DISTO (D1, D110, D2, X3, X4…): the distance characteristic notifies a 4-byte little-endian float in metres
 * (community notes, BLE_PROTOCOL.md §2.3; unverified on our own hardware).
 */
public object LeicaDistoParser : FrameParser {
    override fun parse(frame: ByteArray): DeviceReading? {
        if (frame.size != 4) return null
        val v = f32le(frame, 0)
        if (!v.isFinite() || v <= 0) return null
        return DeviceReading(DeviceValueKind.LENGTH, v, ReadingSource.LASER, Hex.of(frame))
    }
}

/**
 * Bosch GLM C / PLR C (BLE): after the setup command, a measurement arrives as `C0 55 10 06 …` with the distance
 * as a little-endian float in metres at byte 7 (from the BSD-3 notes in ketan/Bosch-GLM50C-Rangefinder,
 * re-implemented here; BLE_PROTOCOL.md §2.3).
 */
public object BoschGlmParser : FrameParser {
    override fun parse(frame: ByteArray): DeviceReading? {
        if (frame.size < 11 || frame[0] != 0xC0.toByte() || frame[1] != 0x55.toByte() ||
            frame[2] != 0x10.toByte() || frame[3] != 0x06.toByte()
        ) return null
        val v = f32le(frame, 7)
        if (!v.isFinite() || v <= 0) return null
        return DeviceReading(DeviceValueKind.LENGTH, v, ReadingSource.LASER, Hex.of(frame))
    }
}

/** "AA"-framed binary commands found in ZHouse (meaning unconfirmed, BLE_PROTOCOL.md §2.2). */
public object AaFrame {
    /** AA + payload + (sum of payload bytes mod 256). */
    public fun sumChecked(payload: ByteArray): ByteArray =
        byteArrayOf(0xAA.toByte()) + payload + payload.sumOf { it.toInt() and 0xFF }.toByte()

    /** frame + XOR of all frame bytes. */
    public fun xorChecked(frame: ByteArray): ByteArray =
        frame + frame.fold(0) { acc, b -> acc xor (b.toInt() and 0xFF) }.toByte()
}

/**
 * ZB-08 (Dialog SPS module, BLE_PROTOCOL.md §4): `AA 00 | register u16 | word count u16 | words | sum`.
 * Register 0x0022 is a reading: words 0–1 = distance in mm (u32 big-endian), word 2 = status (meaning unknown).
 * Everything else (e.g. the meter echoing our 0x01CA writes) is not a reading.
 */
public object AaRegisterParser : FrameParser {
    override fun parse(frame: ByteArray): DeviceReading? {
        if (frame.size < 13 || frame[0] != 0xAA.toByte()) return null
        val u = frame.map { it.toInt() and 0xFF }
        if (u.subList(1, u.lastIndex).sum() and 0xFF != u.last()) return null
        if ((u[2] shl 8 or u[3]) != 0x0022 || (u[4] shl 8 or u[5]) < 2) return null
        val mm = (u[6].toLong() shl 24) or (u[7].toLong() shl 16) or (u[8].toLong() shl 8) or u[9].toLong()
        if (mm <= 0) return null
        return DeviceReading(DeviceValueKind.LENGTH, mm / 1000.0, ReadingSource.LASER, Hex.of(frame))
    }
}

/**
 * ZB-08 virtual key presses: register 0x01CA = key code, a long press is [LONG] + key
 * (confirmed on a real meter with the user watching the display, BLE_PROTOCOL.md §4.1).
 */
public object ZbKey {
    public const val MEAS: Int = 0
    /** Cycles the measuring modes (cosine, area, volume…), like the meter's function key. */
    public const val FUNCTION: Int = 1
    /** Short: add/subtract. Long: next display unit. */
    public const val PLUS_MINUS: Int = 2
    /** Toggles the reference edge (front/rear). */
    public const val REFERENCE: Int = 3
    /** Short: clear. Long: switch the meter off. */
    public const val CLEAR: Int = 4
    /** No function, but the meter beeps and resets its auto-off timer (keep-awake). */
    public const val IDLE: Int = 5
    public const val LONG: Int = 0x10

    public fun press(key: Int, long: Boolean = false): ByteArray =
        AaFrame.sumChecked(byteArrayOf(0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, (key + if (long) LONG else 0).toByte()))
}

/** Which end of the ZB-08 its lengths are measured from. The meter never reports it (BLE_PROTOCOL.md §4.1). */
public enum class MeterEdge { FRONT, REAR;
    public val other: MeterEdge get() = if (this == FRONT) REAR else FRONT
}

/**
 * Finds the active edge from two shots at the same target, before and after a reference-edge switch:
 * the rear edge reads longer by the meter's body length.
 */
public object ZbEdge {
    /** Measured on a real ZB-08: 2.422 m from the front edge, 2.505 m from the rear. */
    public const val BODY_M: Double = 0.083
    private const val TOLERANCE_M = 0.02

    /** The edge that was active for [before]; null if the difference is not the body length (meter moved, target changed). */
    public fun edgeBefore(before: Double, afterSwitch: Double): MeterEdge? {
        val d = afterSwitch - before
        return when {
            kotlin.math.abs(d - BODY_M) <= TOLERANCE_M -> MeterEdge.FRONT
            kotlin.math.abs(d + BODY_M) <= TOLERANCE_M -> MeterEdge.REAR
            else -> null
        }
    }
}

/** A GATT layout to try. Notify/write may be the same characteristic. */
public data class BleProfile(
    val name: String,
    val service: String,
    val notify: List<String>,
    val write: List<String>,
    /** Command for a remote shot, if known. */
    val triggerCommand: ByteArray? = null,
    /** Written before [triggerCommand] when the meter must switch its laser on first (ZB-08). */
    val armCommand: ByteArray? = null,
    /** The meter takes virtual key presses ([ZbKey]): reference edge, unit, mode, clear, off from the app. */
    val remoteKeys: Boolean = false,
    /** Written every few seconds to stop the meter's auto-off, if the user asks for it. Null = not supported. */
    val keepAwakeCommand: ByteArray? = null,
    /**
     * Binary meters: each notification is one frame, decoded by this parser (no newline splitting, a float can
     * contain 0x0A). Null = text meter, assembled and read by the generic ASCII parser.
     */
    val parser: FrameParser? = null,
    /** Written once after notifications are on (e.g. Bosch: switch on measurement indications). */
    val setupCommand: ByteArray? = null,
)

/**
 * Serial-module layouts referenced by ZHouse 26.11.23 (static analysis, BLE_PROTOCOL.md §2.2).
 * Which one the ZHENBING A-100 uses is still unconfirmed: we try them all and remember the winner per device.
 */
public object BleProfiles {
    private fun u16(x: String) = "0000$x-0000-1000-8000-00805f9b34fb"
    public const val CCCD: String = "00002902-0000-1000-8000-00805f9b34fb"


    public val all: List<BleProfile> = listOf(
        BleProfile("Leica DISTO", "3ab10100-f831-4395-b29d-570977d5bf94",
            notify = listOf("3ab10101-f831-4395-b29d-570977d5bf94"), write = listOf("3ab10109-f831-4395-b29d-570977d5bf94"),
            triggerCommand = "g".toByteArray(), parser = LeicaDistoParser),
        // service UUID inferred from the characteristic (same base); matched by characteristic as well
        BleProfile("Bosch GLM C", "02a6c0d0-0451-4000-b000-fb3210111989",
            notify = listOf("02a6c0d1-0451-4000-b000-fb3210111989"), write = listOf("02a6c0d1-0451-4000-b000-fb3210111989"),
            parser = BoschGlmParser, setupCommand = byteArrayOf(0xC0.toByte(), 0x55, 0x02, 0x01, 0x00, 0x1A)),
        BleProfile("Serial FFE0 (HM-10 style)", u16("ffe0"), notify = listOf(u16("ffe1")), write = listOf(u16("ffe1"), u16("ffe2"))),
        BleProfile("Serial FFF0", u16("fff0"), notify = listOf(u16("fff1"), u16("fff7")), write = listOf(u16("fff2"))),
        BleProfile("Serial FFB0", u16("ffb0"), notify = listOf(u16("ffb2")), write = listOf(u16("ffb1"))),
        BleProfile("Serial FF10", u16("ff10"), notify = listOf(u16("ff12")), write = listOf(u16("ff11"))),
        BleProfile("Dialog SPS", "0783b03e-8535-b5a0-7140-a304d2495cb7",
            notify = listOf("0783b03e-8535-b5a0-7140-a304d2495cb8"), write = listOf("0783b03e-8535-b5a0-7140-a304d2495cba"),
            // shortcut: assumes every Dialog SPS meter speaks the ZB-08 register protocol; split by device name if a text one turns up
            // MEAS twice: the first press switches the laser on (or measures, if it was on already), the second measures
            triggerCommand = ZbKey.press(ZbKey.MEAS), armCommand = ZbKey.press(ZbKey.MEAS), parser = AaRegisterParser,
            remoteKeys = true, keepAwakeCommand = ZbKey.press(ZbKey.IDLE)),
        BleProfile("Nordic UART", "6e400001-b5a3-f393-e0a9-e50e24dcca9e",
            notify = listOf("6e400003-b5a3-f393-e0a9-e50e24dcca9e"), write = listOf("6e400002-b5a3-f393-e0a9-e50e24dcca9e")),
    )

    /** First known profile among the services (or, failing that, the characteristics) a device exposes. */
    public fun match(serviceUuids: List<String>, characteristicUuids: List<String> = emptyList()): BleProfile? {
        val set = serviceUuids.map { it.lowercase() }.toSet()
        val chars = characteristicUuids.map { it.lowercase() }.toSet()
        return all.firstOrNull { it.service in set } ?: all.firstOrNull { p -> p.notify.any { it in chars } }
    }
}
