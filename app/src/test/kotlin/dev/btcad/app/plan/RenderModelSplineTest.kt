package dev.btcad.app.plan

import dev.btcad.dxf.DxfReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F-01: splines (e.g. text-to-cad's outline text) are drawn, and only their ends are snap points. */
class RenderModelSplineTest {
    @Test fun `a spline becomes line segments and snaps only at its ends`() {
        val dxf = """
            0
            SECTION
            2
            ENTITIES
            0
            SPLINE
            5
            2A
            8
            ROOM NOTE
            70
            8
            71
            3
            72
            8
            73
            4
            74
            0
            40
            0.0
            40
            0.0
            40
            0.0
            40
            0.0
            40
            1.0
            40
            1.0
            40
            1.0
            40
            1.0
            10
            0.0
            20
            0.0
            10
            1.0
            20
            2.0
            10
            3.0
            20
            2.0
            10
            4.0
            20
            0.0
            0
            ENDSEC
            0
            EOF
        """.trimIndent()
        val model = RenderModel.build(DxfReader.read(dxf.toByteArray()))
        val segments = model.batches.single { it.layer == "ROOM NOTE" }.lines.size / 4
        assertTrue("curve drawn as many segments, got $segments", segments >= 8)
        assertEquals(2, model.shapes.single().points.size)
    }
}
