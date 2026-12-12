package dev.btcad.app.export

import dev.btcad.app.plan.RenderModel
import dev.btcad.app.renderReportPages
import dev.btcad.dxf.DimensionDetector
import dev.btcad.dxf.DxfReader
import dev.btcad.measure.LengthUnit
import dev.btcad.measure.MeasurementSession
import dev.btcad.measure.Report
import dev.btcad.measure.Tolerance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** F-13: the report lays out from a real plan; the pages go next to the simulation screenshots for review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportPdfTest {
    @Test fun `report lays out the plan and every section and spills onto new pages`() {
        val source = javaClass.getResourceAsStream("/exploded_dims_utm.dxf")!!.readBytes()
        val doc = DxfReader.read(source)
        val s = MeasurementSession()
        s.importDimensions(DimensionDetector.detect(doc))
        val slots = s.state.value.slots
        s.addManualReading(slots[0].id, "10,590", LengthUnit.M)
        s.addManualReading(slots[1].id, "8,26", LengthUnit.M)
        val st = s.state.value
        val report = Report.build(st, "exploded_dims_utm.dxf", Tolerance.custom(0.005), "ZHENBING A-100", decimalComma = true)
        val out = File("build/simulation").apply { mkdirs() }

        val pages = renderReportPages(report, st, RenderModel.build(doc), out, "report_page")

        assertEquals("tables on page 1, the AI assistant page after", 2, pages.size)
        assertTrue(pages.first().length() > 5_000)

        // 80 rows do not fit one page: the table continues with its header on the next
        val long = report.copy(distances = List(80) { report.distances[it % report.distances.size].copy(no = it + 1) })
        assertTrue(renderReportPages(long, st, RenderModel.build(doc), out, "report_long_page").size >= 2)
    }
}
