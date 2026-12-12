package dev.btcad.dxf

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DimensionDetectorTest {
    private val doc = DxfReader.read(fixture("exploded_dims_utm.dxf"))
    private val dims = DimensionDetector.detect(doc)

    @Test fun `finds all ten exploded dimensions and ignores the distractor (F-03)`() {
        assertEquals(10, dims.size)
        assertTrue(dims.none { it.rawText == "2026" })
        assertTrue(dims.all { it.origin == DimensionOrigin.EXPLODED })
    }

    @Test fun `parses comma and dot decimals`() {
        assertNotNull(dims.find { it.annotatedValue == 1.575 })
        assertNotNull(dims.find { it.annotatedValue == 1.567 })
    }

    @Test fun `keeps the parenthesised note and flags the mismatch`() {
        val d = dims.single { it.note != null }
        assertEquals(11.25, d.annotatedValue)
        assertEquals("Plan 11,180", d.note)
        // drawn distance from (0,0) to (5,10) is 11.180
        assertEquals(11.180, d.drawnLength, 1e-3)
        assertTrue(d.annotationDiffers)
    }

    @Test fun `extension lines lead to the measured feature points`() {
        // house south side: dimension line is 1 m below, feature points are the house corners
        val d = dims.single { it.annotatedValue == 10.584 && it.featureA.y < 5809810.5 }
        assertEquals(5809810.0, d.featureA.y, 1e-9)
        assertEquals(5809810.0, d.featureB.y, 1e-9)
        assertEquals(10.584, d.drawnLength, 1e-9)
        assertTrue(!d.annotationDiffers)
        assertEquals(4, d.sourceHandles.size) // dim line, text, two extension lines
    }

    @Test fun `without extension lines the dimension line itself is used`() {
        val d = dims.single { it.annotatedValue == 3.416 }
        assertEquals(2, d.sourceHandles.size)
        assertEquals(3.416, d.drawnLength, 1e-9)
    }

    @Test fun `perpendicular dimensions sharing a corner stay separate`() {
        val corner = DimensionDetector.detect(DxfReader.read(fixture("corner_dims.dxf")))
        assertEquals(3, corner.size)
        corner.forEach { assertEquals(it.annotatedValue!!, it.drawnLength, 1e-9) }
    }

    @Test fun `linear dimension measures the projection, not the diagonal`() {
        val d = DetectedDimension(
            featureA = dev.btcad.geometry.Vec2(0.0, 0.0), featureB = dev.btcad.geometry.Vec2(3.0, 0.5),
            annotatedValue = 3.0, note = null, rawText = "3,000", origin = DimensionOrigin.EXPLODED,
            sourceHandles = emptyList(), layer = "BEMASSUNG", direction = dev.btcad.geometry.Vec2(1.0, 0.0),
        )
        assertEquals(3.0, d.drawnLength, 1e-12)
        assertTrue(!d.annotationDiffers)
    }

    @Test fun `native DIMENSION entities become slots too`() {
        val native = DimensionDetector.detect(DxfReader.read(fixture("native_dims.dxf")))
        assertEquals(2, native.size)
        assertTrue(native.all { it.origin == DimensionOrigin.NATIVE })
        assertEquals(4.25, native[0].drawnLength, 1e-9)
        assertEquals(5.0, native[1].drawnLength, 1e-9)
        assertNull(native[0].annotatedValue)
    }

    @Test fun `value parser`() {
        assertEquals(DimensionText(3.245, "Plan 3,210"), DimensionText.parse("3,245 (Plan 3,210)"))
        assertEquals(DimensionText(12.77, null), DimensionText.parse(" 12,770 "))
        assertNull(DimensionText.parse("Baum 1"))
        assertNull(DimensionText.parse("2026"))
    }
}
