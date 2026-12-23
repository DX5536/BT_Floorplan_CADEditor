package dev.btcad.measure.device

import dev.btcad.measure.ReadingSource
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FrameParsingTest {
    private fun ascii(s: String) = s.toByteArray(Charsets.US_ASCII)

    @Test fun `generic ascii parser understands common meter outputs`() {
        val p = GenericAsciiParser()
        assertEquals(1.234, p.parse(ascii("1.234m\r\n"))!!.value, 1e-12)
        assertEquals(1.234, p.parse(ascii("D: 1234 mm"))!!.value, 1e-12)
        assertEquals(0.1234, p.parse(ascii("12,34cm"))!!.value, 1e-12)
        assertEquals(0.3048, p.parse(ascii("1.000ft"))!!.value, 1e-12)
        val noUnit = p.parse(ascii("10.584"))!!
        assertEquals(10.584, noUnit.value, 1e-12)
        assertTrue(noUnit.needsConfirmation)
        assertNull(p.parse(ascii("OK")))
    }

    @Test fun `tape and angle markers are recognised`() {
        val p = GenericAsciiParser()
        assertEquals(ReadingSource.TAPE, p.parse(ascii("TAPE 1.250m"))!!.source)
        val angle = p.parse(ascii("ANG 12.5°"))!!
        assertEquals(DeviceValueKind.ANGLE, angle.kind)
        assertEquals(12.5, angle.value, 1e-12)
    }

    @Test fun `assembler joins fragments and splits on newline or gap`() {
        val a = FrameAssembler(gapMillis = 80)
        assertTrue(a.feed(ascii("1.2"), nowMillis = 0).isEmpty())
        assertEquals(listOf("1.234m"), a.feed(ascii("34m\r\n2.0"), nowMillis = 10).map { String(it) })
        // no newline, but the gap elapsed -> flush
        assertEquals(listOf("2.0"), a.flushIfIdle(nowMillis = 100).map { String(it) })
        assertTrue(a.flushIfIdle(nowMillis = 200).isEmpty())
    }

    @Test fun `AA framed commands seen in ZHouse have sum checksums`() {
        assertArrayEquals(
            byteArrayOf(0xAA.toByte(), 0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, 0x00, 0xCC.toByte()),
            AaFrame.sumChecked(byteArrayOf(0x00, 0x01, 0xCA.toByte(), 0x00, 0x01, 0x00, 0x00)),
        )
        assertArrayEquals(
            byteArrayOf(0xAA.toByte(), 0x55, 0x83.toByte(), 0x00, 0x0D, 0x71),
            AaFrame.xorChecked(byteArrayOf(0xAA.toByte(), 0x55, 0x83.toByte(), 0x00, 0x0D)),
        )
    }

    @Test fun `profiles cover the serial modules found in ZHouse`() {
        val uuids = BleProfiles.all.map { it.service.lowercase() }
        assertTrue("0000ffe0-0000-1000-8000-00805f9b34fb" in uuids)
        assertTrue("0000fff0-0000-1000-8000-00805f9b34fb" in uuids)
        assertTrue(BleProfiles.all.any { it.name == "Leica DISTO" })
        assertEquals("0000ffe0-0000-1000-8000-00805f9b34fb", BleProfiles.match(listOf("0000FFE0-0000-1000-8000-00805F9B34FB"))!!.service)
        assertNull(BleProfiles.match(listOf("0000180f-0000-1000-8000-00805f9b34fb")))
    }

    @Test fun `hex helpers`() {
        assertEquals("AA 55 0D", Hex.of(byteArrayOf(0xAA.toByte(), 0x55, 0x0D)))
    }

    @Test fun `UTF-8 degree sign without ANG prefix is an angle, not a length`() {
        val r = GenericAsciiParser().parse("12.5°".toByteArray(Charsets.UTF_8))!!
        assertEquals(DeviceValueKind.ANGLE, r.kind)
        assertEquals(12.5, r.value, 1e-12)
    }

    private fun f32le(v: Float) = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putFloat(v).array()

    @Test fun `Leica DISTO sends the distance as a little-endian float in metres (F-07)`() {
        val r = LeicaDistoParser.parse(f32le(3.245f))!!
        assertEquals(DeviceValueKind.LENGTH, r.kind)
        assertEquals(3.245, r.value, 1e-6)
        assertNull(LeicaDistoParser.parse(ascii("12")), "not 4 bytes: not a Leica distance")
    }

    @Test fun `Bosch GLM C measurement frame carries metres at byte 7 (F-07)`() {
        // C0 55 10 06 = measurement result; 3 bytes we do not need; float32 LE; trailing bytes ignored
        val frame = byteArrayOf(0xC0.toByte(), 0x55, 0x10, 0x06, 0, 0, 0) + f32le(10.584f) + byteArrayOf(0, 0, 0, 0)
        assertEquals(10.584, BoschGlmParser.parse(frame)!!.value, 1e-5)
        assertNull(BoschGlmParser.parse(byteArrayOf(0xC0.toByte(), 0x55, 0x02, 0x01, 0x00, 0x1A)), "an ack is not a reading")
    }

    private fun zb(vararg b: Int) = AaFrame.sumChecked(ByteArray(b.size) { b[it].toByte() })

    @Test fun `ZB-08 distance register 0x0022 carries millimetres as u32 big-endian (F-07)`() {
        // AA 00 | reg 0022 | 3 words | 0000 0127 | 0020 (status, ignored) | sum
        val r = AaRegisterParser.parse(zb(0x00, 0x00, 0x22, 0x00, 0x03, 0x00, 0x00, 0x01, 0x27, 0x00, 0x20))!!
        assertEquals(0.295, r.value, 1e-12)
        assertEquals(ReadingSource.LASER, r.source)
        assertEquals(DeviceValueKind.LENGTH, r.kind)
        assertEquals(2.523, AaRegisterParser.parse(zb(0x00, 0x00, 0x22, 0x00, 0x03, 0x00, 0x00, 0x09, 0xDB, 0x00, 0x23))!!.value, 1e-12)
    }

    @Test fun `ZB-08 command echoes and bad checksums are not readings (F-07)`() {
        assertNull(AaRegisterParser.parse(ZbKey.press(ZbKey.MEAS)), "echo of a key write")
        val bad = zb(0x00, 0x00, 0x22, 0x00, 0x03, 0x00, 0x00, 0x01, 0x27, 0x00, 0x20).also { it[it.lastIndex]++ }
        assertNull(AaRegisterParser.parse(bad))
    }

    @Test fun `ZB-08 Shoot presses MEAS twice and never the function key (F-07)`() {
        val p = BleProfiles.match(listOf("0783b03e-8535-b5a0-7140-a304d2495cb7"))!!
        val meas = zb(0x00, 0x01, 0xCA, 0x00, 0x01, 0x00, 0x00) // AA 00 01 CA 00 01 00 00 CC, seen working on the meter
        assertArrayEquals(meas, p.armCommand, "the function key (1) put the meter in cosine mode")
        assertArrayEquals(meas, p.triggerCommand)
        assertTrue(p.parser === AaRegisterParser)
        assertTrue(p.remoteKeys)
    }

    @Test fun `ZB-08 key frames - long press adds 0x10, checksum is the byte sum (F-07)`() {
        assertEquals("AA 00 01 CA 00 01 00 03 CF", Hex.of(ZbKey.press(ZbKey.REFERENCE)))
        assertEquals("AA 00 01 CA 00 01 00 12 DE", Hex.of(ZbKey.press(ZbKey.PLUS_MINUS, long = true)))
        assertEquals("AA 00 01 CA 00 01 00 14 E0", Hex.of(ZbKey.press(ZbKey.CLEAR, long = true)))
        assertArrayEquals(ZbKey.press(ZbKey.IDLE), BleProfiles.match(listOf("0783b03e-8535-b5a0-7140-a304d2495cb7"))!!.keepAwakeCommand)
    }

    @Test fun `binary profiles are matched by characteristic when the service is unknown`() {
        val p = BleProfiles.match(listOf("0000180f-0000-1000-8000-00805f9b34fb"), listOf("02a6c0d1-0451-4000-b000-fb3210111989"))
        assertEquals("Bosch GLM C", p?.name)
        assertTrue(p!!.parser === BoschGlmParser)
        assertEquals("Leica DISTO", BleProfiles.match(listOf("3AB10100-F831-4395-B29D-570977D5BF94"))?.name)
    }

    @Test fun `ZB-08 edge is found from a shot before and after switching it (F-07)`() {
        assertEquals(MeterEdge.FRONT, ZbEdge.edgeBefore(2.422, 2.505), "values from the real meter: rear reads longer")
        assertEquals(MeterEdge.REAR, ZbEdge.edgeBefore(2.505, 2.422))
        assertNull(ZbEdge.edgeBefore(2.422, 2.900), "meter moved between the shots: unknown, not a guess")
        assertNull(ZbEdge.edgeBefore(2.422, 2.423))
    }
}
