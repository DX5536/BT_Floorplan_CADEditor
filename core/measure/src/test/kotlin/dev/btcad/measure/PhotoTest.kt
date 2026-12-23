package dev.btcad.measure

import dev.btcad.geometry.AxisLock
import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** F-33: photos of hard-to-describe spots, with a note and an optional link to a measurement. */
class PhotoTest {
    private fun session(): Pair<MeasurementSession, MeasurementSlot> {
        val s = MeasurementSession(now = { 1_765_540_000_000L })
        val d = s.addDistance(Vec2(0.0, 0.0), Vec2(4.0, 0.0), AxisLock.FREE)
        return s to d
    }

    @Test fun `adding, editing and removing a photo are undo steps`() {
        val (s, d) = session()
        val p = s.addPhoto(slotId = d.id)
        assertEquals("${p.id}.jpg", p.file)
        assertEquals(d.id, p.slotId)
        assertEquals(1_765_540_000_000L, p.takenAt)
        s.updatePhoto(p.id, note = "Niche behind the radiator", slotId = null, marked = true)
        val edited = s.state.value.photos.single()
        assertEquals("Niche behind the radiator", edited.note)
        assertNull(edited.slotId)
        assertEquals("${p.id}_marked.jpg", edited.shownFile)
        s.removePhoto(p.id)
        assertTrue(s.state.value.photos.isEmpty())
        s.undo()
        assertEquals(edited, s.state.value.photos.single())
        s.undo(); s.undo()
        assertTrue(s.state.value.photos.isEmpty())
    }

    @Test fun `removing a slot keeps its photos but unlinks them`() {
        val (s, d) = session()
        s.addPhoto(slotId = d.id)
        s.removeSlot(d.id)
        assertNull(s.state.value.photos.single().slotId)
    }

    @Test fun `photos survive save and load, and ids continue after them`() {
        val (s, d) = session()
        s.addPhoto(slotId = d.id)
        s.updatePhoto(s.state.value.photos.single().id, note = "Tab\there, line\nbreak", slotId = d.id, marked = true)
        val saved = Project("a.dxf", "h", Tolerance.custom(0.005), s.state.value)
        val back = ProjectCodec.decode(ProjectCodec.encode(saved))!!
        assertEquals(saved.state.photos, back.state.photos)
        val again = MeasurementSession()
        again.restore(back.state, Tolerance.custom(0.005))
        val next = again.addPhoto()
        assertTrue(next.id !in back.state.photos.map { it.id } && next.id !in back.state.slots.map { it.id })
    }

    @Test fun `projects saved before photos existed still load`() {
        val old = "BTCAD-PROJECT\t1\nP\ta.dxf\th\tBUILDING\nA\t\\0\nQ\t\nEND\n"
        assertTrue(ProjectCodec.decode(old)!!.state.photos.isEmpty())
    }

    @Test fun `report lists photos with their slot number and writes a prompt for another AI`() {
        val (s, d) = session()
        s.select(d.id)
        s.addManualReading(d.id, "4,012", LengthUnit.M)
        val p = s.addPhoto(slotId = d.id)
        s.updatePhoto(p.id, note = "Pipe box", slotId = d.id, marked = true)
        s.addPhoto()
        val r = Report.build(s.state.value, "Haus.dxf", Tolerance.custom(0.005), null, decimalComma = true, zone = java.time.ZoneOffset.UTC)
        assertEquals(2, r.photos.size)
        assertEquals(1, r.photos[0].no)
        assertEquals("Pipe box", r.photos[0].note)
        assertEquals(1, r.photos[0].slotNo)
        assertEquals("${p.id}_marked.jpg", r.photos[0].file)
        assertNull(r.photos[1].slotNo)
        val prompt = r.aiPrompt
        assertTrue("Haus.dxf" in prompt)
        assertTrue("read-only" in prompt)
        assertTrue("decimal comma" in prompt)
        assertTrue("1;2-point distance 1;4,000;4,012;+0,012;WARN;manual" in prompt, prompt)
        assertTrue("P1;1;Pipe box" in prompt, prompt)
    }

    @Test fun `a semicolon in a note does not shift the prompt's columns`() {
        val (s, d) = session()
        s.updatePhoto(s.addPhoto(slotId = d.id).id, note = "Wand; Nord\nlinks", slotId = d.id, marked = false)
        val prompt = Report.build(s.state.value, "Haus.dxf", Tolerance.custom(0.005), null, decimalComma = true, zone = java.time.ZoneOffset.UTC).aiPrompt
        assertTrue("P1;1;Wand, Nord links" in prompt, prompt)
    }
}
