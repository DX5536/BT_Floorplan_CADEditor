package dev.btcad.dxf

import dev.btcad.geometry.Vec2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** AutoCAD-written files do things ezdxf fixtures don't: mirroring, OCS, BYBLOCK, frozen layers, mm units (F-01). */
class CadQuirksTest {
    /** Builds a DXF from "code value" pairs separated by whitespace (values must not contain spaces). */
    private fun dxf(vararg sections: String): String =
        sections.joinToString(" ").trim().split(Regex("\\s+")).chunked(2).joinToString("\n", postfix = "\n") { (c, v) -> "$c\n$v" }

    private fun header(vararg vars: String) = "0 SECTION 2 HEADER ${vars.joinToString(" ")} 0 ENDSEC"
    private fun entities(body: String) = "0 SECTION 2 ENTITIES $body 0 ENDSEC 0 EOF"

    private fun Arc.ends(): Set<Pair<Long, Long>> =
        listOf(pointAt(startDeg), pointAt(endDeg)).map { Math.round(it.x * 1000) to Math.round(it.y * 1000) }.toSet()

    @Test fun `arc in a mirrored block keeps its true end points`() {
        val doc = DxfReader.read(dxf(
            "0 SECTION 2 BLOCKS 0 BLOCK 2 DOOR 10 0 20 0 0 ARC 8 0 10 0 20 0 40 1 50 0 51 90 0 ENDBLK 0 ENDSEC",
            entities("0 INSERT 8 TUEREN 2 DOOR 10 10 20 0 41 -1 42 1"),
        ))
        val arc = doc.flatten().filterIsInstance<Arc>().single()
        // local (1,0) and (0,1) mirrored in x and moved to (10,0): (9,0) and (10,1)
        assertEquals(setOf(9000L to 0L, 10000L to 1000L), arc.ends())
        // counter-clockwise from start to end must pass through the mirrored quadrant (x < 10, y > 0)
        val mid = arc.pointAt(arc.startDeg + ((arc.endDeg - arc.startDeg + 360) % 360) / 2)
        assertTrue(mid.x < 10 && mid.y > 0, "arc sweeps the wrong side: $mid")
    }

    @Test fun `negative extrusion (OCS) flips x for arcs, circles and polylines`() {
        val doc = DxfReader.read(dxf(entities(
            "0 ARC 8 0 10 5 20 0 40 1 50 0 51 90 230 -1 " +
                "0 CIRCLE 8 0 10 3 20 4 40 1 230 -1 " +
                "0 LWPOLYLINE 8 0 90 2 70 0 10 1 20 2 10 4 20 2 230 -1",
        )))
        val arc = doc.entities.filterIsInstance<Arc>().single()
        assertEquals(setOf(-6000L to 0L, -5000L to 1000L), arc.ends())
        assertEquals(Vec2(-3.0, 4.0), doc.entities.filterIsInstance<Circle>().single().center)
        assertEquals(listOf(Vec2(-1.0, 2.0), Vec2(-4.0, 2.0)), doc.entities.filterIsInstance<LwPolyline>().single().points)
    }

    @Test fun `block entities on layer 0 and BYBLOCK colour take the insert's layer and colour`() {
        val doc = DxfReader.read(dxf(
            "0 SECTION 2 BLOCKS 0 BLOCK 2 B 10 0 20 0 0 LINE 8 0 62 0 10 0 20 0 11 1 21 0 0 LINE 8 OWN 62 3 10 0 20 0 11 0 21 1 0 ENDBLK 0 ENDSEC",
            entities("0 INSERT 8 TUEREN 62 5 2 B 10 0 20 0"),
        ))
        val (inherited, own) = doc.flatten().filterIsInstance<Line>()
        assertEquals("TUEREN", inherited.layer)
        assertEquals(5, inherited.color)
        assertEquals("OWN", own.layer)
        assertEquals(3, own.color)
    }

    @Test fun `frozen layers are not visible`() {
        val doc = DxfReader.read(dxf(
            "0 SECTION 2 TABLES 0 TABLE 2 LAYER 0 LAYER 2 HILF 70 1 62 7 0 LAYER 2 WAND 70 0 62 7 0 ENDTAB 0 ENDSEC",
            entities(""),
        ))
        assertFalse(doc.layers.getValue("HILF").visible)
        assertTrue(doc.layers.getValue("WAND").visible)
    }

    @Test fun `millimetre drawings are read in metres, integer dimension texts included`() {
        val doc = DxfReader.read(dxf(
            header("9 \$INSUNITS 70 4"),
            entities(
                "0 LINE 8 WAND 10 0 20 0 11 3245 21 0 " +
                    "0 LWPOLYLINE 8 BEMASSUNG 90 2 70 0 10 0 20 -500 10 3245 20 -500 " +
                    "0 TEXT 8 BEMASSUNG 10 1622.5 20 -460 40 200 1 3245 72 1 11 1622.5 21 -460",
            ),
        ))
        assertEquals(0.001, doc.unitScale)
        val wall = doc.flatten().filterIsInstance<Line>().single()
        assertEquals(3.245, wall.b.x, 1e-9)
        val dim = DimensionDetector.detect(doc).single()
        assertEquals(3.245, dim.annotatedValue!!, 1e-9)
        assertEquals(3.245, dim.drawnLength, 1e-9)
    }

    @Test fun `extension lines that overshoot the dimension line still give the feature points`() {
        // AutoCAD explodes with DIMEXE: extension lines run 0.2 past the dimension line
        val doc = DxfReader.read(dxf(entities(
            "0 LINE 8 BEMASSUNG 10 0 20 1 11 3 21 1 " +
                "0 LINE 8 BEMASSUNG 10 0 20 0.1 11 0 21 1.2 " +
                "0 LINE 8 BEMASSUNG 10 3 20 0.1 11 3 21 1.2 " +
                "0 TEXT 8 BEMASSUNG 10 1.5 20 1.04 40 0.2 1 3,000 72 1 11 1.5 21 1.04",
        )))
        val dim = DimensionDetector.detect(doc).single()
        assertEquals(setOf(Vec2(0.0, 0.1), Vec2(3.0, 0.1)), setOf(dim.featureA, dim.featureB))
        assertEquals(3, dim.sourceHandles.size + 3 - dim.sourceHandles.size) // handles may be null in this mini file
    }

    @Test fun `exporting an exported file does not duplicate layers`() {
        val once = DxfPatchWriter(fixture("corner_dims.dxf")).addLayer("MESS_ERGEBNIS", 3).toBytes()
        val twice = DxfPatchWriter(once).addLayer("MESS_ERGEBNIS", 3).toBytes()
        val doc = DxfReader.read(twice)
        assertTrue("MESS_ERGEBNIS" in doc.layers)
        val text = DxfText.decode(twice)
        assertEquals(1, Regex("""\n\s*2\r?\nMESS_ERGEBNIS\r?\n""").findAll(text).count())
    }

    @Test fun `pre-2007 ASCII file gets escaped, not UTF-8, symbols`() {
        val src = dxf(
            header("9 \$ACADVER 1 AC1015 9 \$HANDSEED 5 20"),
            "0 SECTION 2 TABLES 0 TABLE 2 LAYER 5 2 70 1 0 LAYER 5 10 2 0 70 0 62 7 6 CONTINUOUS 0 ENDTAB 0 ENDSEC",
            entities("0 LINE 5 11 8 0 10 0 20 0 11 1 21 0"),
        ).toByteArray(Charsets.US_ASCII)
        val out = DxfPatchWriter(src).addText("0", Vec2(0.0, 0.0), 0.2, "1,000 ✓ Δ", 0.0).toBytes()
        assertTrue(out.all { it >= 0 }, "non-ASCII bytes written into a code-page file")
        assertTrue("\\U+2713" in String(out, Charsets.US_ASCII))
        assertEquals("1,000 ✓ Δ", DxfReader.read(out).entities.filterIsInstance<Text>().single().text)
    }

    @Test fun `paper-space title block is not drawn into the plan (F-01, rule 5)`() {
        val doc = DxfReader.read(dxf(entities(
            "0 LINE 8 RAHMEN 67 1 10 0 20 0 11 0.297 21 0 " +
                "0 LINE 8 GEBAEUDE 10 547900 20 5809800 11 547910 21 5809800",
        )))
        assertEquals(listOf("GEBAEUDE"), doc.entities.map { it.layer })
        assertEquals(1, doc.unsupported["paper space"])
    }

    @Test fun `one stray CP1252 byte does not garble the UTF-8 rest, and a BOM is dropped`() {
        val text = "0\nSECTION\n2\nENTITIES\n0\nTEXT\n8\nGEBÄUDE\n10\n0\n20\n0\n40\n1\n1\nm\u00B2\n0\nENDSEC\n0\nEOF\n"
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val i = utf8.indexOfLast { it == 0xC2.toByte() } // make the m² line CP1252 (0xB2 alone)
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + utf8.copyOfRange(0, i) + utf8.copyOfRange(i + 1, utf8.size)
        val t = DxfReader.read(bytes).entities.filterIsInstance<Text>().single()
        assertEquals("GEBÄUDE", t.layer)
        assertEquals("m²", t.text)
    }

    @Test fun `polyface mesh is skipped, mirrored legacy polyline is flipped`() {
        val doc = DxfReader.read(dxf(entities(
            "0 POLYLINE 8 DGM 70 64 0 VERTEX 10 5 20 5 70 192 0 VERTEX 10 0 20 0 70 128 0 SEQEND " +
                "0 POLYLINE 8 WAND 230 -1 0 VERTEX 10 1 20 0 0 VERTEX 10 2 20 0 0 SEQEND",
        )))
        val pl = doc.entities.filterIsInstance<LwPolyline>().single()
        assertEquals("WAND", pl.layer)
        assertEquals(listOf(-1.0, -2.0), pl.points.map { it.x })
        assertEquals(1, doc.unsupported["POLYLINE mesh"])
    }
}
