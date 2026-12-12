package dev.btcad.app

import androidx.test.core.app.ApplicationProvider
import java.io.File

/** Saved projects live in the app's files dir, which Robolectric keeps between test classes: start each test clean. */
fun clearProjects() {
    File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "projects").deleteRecursively()
}

/** Draws the report's pages into PNGs (2x) for review; Robolectric has no native PDF writer. Returns the page files. */
fun renderReportPages(
    report: dev.btcad.measure.Report,
    st: dev.btcad.measure.SessionState,
    plan: dev.btcad.app.plan.RenderModel?,
    dir: File,
    prefix: String,
    photo: (String) -> android.graphics.Bitmap? = { null },
): List<File> {
    val files = ArrayList<File>()
    var bmp: android.graphics.Bitmap? = null
    dev.btcad.app.export.ReportPdf.layout(report, st, plan, photo, object : dev.btcad.app.export.ReportPdf.Pages {
        override fun start(number: Int): android.graphics.Canvas {
            files += File(dir, "${prefix}$number.png")
            bmp = android.graphics.Bitmap.createBitmap(
                dev.btcad.app.export.ReportPdf.PAGE_WIDTH * 2, dev.btcad.app.export.ReportPdf.PAGE_HEIGHT * 2,
                android.graphics.Bitmap.Config.ARGB_8888,
            ).apply { eraseColor(android.graphics.Color.WHITE) }
            return android.graphics.Canvas(bmp!!).apply { scale(2f, 2f) }
        }
        override fun end() {
            files.last().outputStream().use { bmp!!.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    })
    return files
}

/** A made-up site photo (wall, window, niche) for the photo tests: no real photos in the repo. */
fun writeSyntheticPhoto(f: File, w: Int = 1600, h: Int = 1200) {
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = android.graphics.Paint()
    c.drawColor(0xFFD7D2C8.toInt()) // plaster
    p.color = 0xFF9E9A92.toInt(); c.drawRect(0f, h * 0.82f, w.toFloat(), h.toFloat(), p) // floor
    p.color = 0xFFB3D4E8.toInt(); c.drawRect(w * 0.10f, h * 0.18f, w * 0.38f, h * 0.55f, p) // window
    p.color = 0xFF8C877E.toInt(); c.drawRect(w * 0.55f, h * 0.45f, w * 0.80f, h * 0.82f, p) // niche
    p.color = 0xFFEEEEEE.toInt(); c.drawRect(w * 0.58f, h * 0.60f, w * 0.77f, h * 0.78f, p) // radiator
    f.parentFile?.mkdirs()
    f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
}
