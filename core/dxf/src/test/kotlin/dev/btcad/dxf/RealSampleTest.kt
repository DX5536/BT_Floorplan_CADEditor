package dev.btcad.dxf

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File

/**
 * Opt-in check against a real client plan (never committed):
 *   DXF_SAMPLE="Z:/…/AmMoore19D_Lageplan_A4_Ver7.dxf" ./gradlew :core:dxf:test
 * Roadmap M2 target: >= 150 of 158 exploded dimensions detected.
 */
@EnabledIfEnvironmentVariable(named = "DXF_SAMPLE", matches = ".+")
class RealSampleTest {
    @Test fun `detects the dimensions of the real Lageplan`() {
        val bytes = File(System.getenv("DXF_SAMPLE")).readBytes()
        val doc = DxfReader.read(bytes)
        val dims = DimensionDetector.detect(doc)
        val texts = doc.entities.filterIsInstance<Text>().count { DimensionDetector.isDimensionLayer(it.layer) && DimensionText.parse(it.text) != null }
        println("entities=${doc.entities.size} dimTexts=$texts detected=${dims.size} differing=${dims.count { it.annotationDiffers }} unsupported=${doc.unsupported}")
        dims.filter { it.annotationDiffers }.take(10).forEach { println("  ${it.rawText}  drawn=${"%.3f".format(it.drawnLength)}") }
        assertTrue(texts == 0 || dims.size >= texts * 0.95, "detected ${dims.size} of $texts")
        val roundTrip = DxfReader.read(DxfPatchWriter(bytes).addLayer("MESS_ERGEBNIS", 3).toBytes())
        assertTrue(roundTrip.entities == doc.entities)
    }
}
