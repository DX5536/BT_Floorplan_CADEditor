package dev.btcad.app.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.hypot
import kotlin.math.max

/**
 * Photo files for F-33. Every image is stored upright and at most [MAX_EDGE] px on its long edge: enough to read
 * a scribbled number, small enough to keep the PDF report and memory in check (a phone photo is 4000+ px).
 */
object PhotoFiles {
    const val MAX_EDGE = 2048

    /** Reads an image (camera file or gallery stream), fixes EXIF rotation, scales it down and writes a JPEG. */
    fun normalize(open: () -> InputStream?, out: File): Boolean = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            false
        } else {
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE) sample *= 2
            val raw = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            if (raw == null) {
                false
            } else {
                val degrees = open()?.use { rotationOf(it) } ?: 0
                val scale = minOf(1f, MAX_EDGE.toFloat() / max(raw.width, raw.height))
                val m = Matrix().apply { postScale(scale, scale); postRotate(degrees.toFloat()) }
                val upright = if (scale < 1f || degrees != 0) Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true) else raw
                writeJpeg(upright, out)
            }
        }
    } catch (e: IOException) {
        Log.e("PhotoFiles", "cannot read photo", e); false
    } catch (e: OutOfMemoryError) {
        Log.e("PhotoFiles", "photo too large", e); false
    }

    fun writeJpeg(bmp: Bitmap, out: File): Boolean = try {
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, out.name + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (!tmp.renameTo(out)) { out.delete(); tmp.renameTo(out) }
        true
    } catch (e: IOException) {
        Log.e("PhotoFiles", "cannot write ${out.name}", e); false
    }

    /** Decodes for display; [maxEdge] smaller than the file gives a cheap thumbnail. */
    fun load(f: File, maxEdge: Int = MAX_EDGE): Bitmap? {
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun rotationOf(s: InputStream): Int = when (ExifInterface(s).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }
}

/** Markup on a photo, in image pixels so it lands in the same place on screen and in the saved copy. */
sealed interface Mark {
    data class Pen(val points: List<Pair<Float, Float>>) : Mark
    /** A dimension line with its length, like ZHouse's ruler. */
    data class Ruler(val ax: Float, val ay: Float, val bx: Float, val by: Float, val label: String) : Mark
    data class Label(val x: Float, val y: Float, val text: String) : Mark
}

object MarkPainter {
    private const val RED = 0xFFE53935.toInt()

    /** Line width for an image: thick enough to see on a phone and in print, whatever the resolution. */
    fun unit(w: Int, h: Int): Float = max(w, h) / 220f

    fun draw(c: Canvas, marks: List<Mark>, w: Int, h: Int) {
        val u = unit(w, h)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = RED; strokeWidth = u; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        for (m in marks) when (m) {
            is Mark.Pen -> {
                val p = android.graphics.Path()
                m.points.firstOrNull()?.let { (x, y) -> p.moveTo(x, y) }
                m.points.drop(1).forEach { (x, y) -> p.lineTo(x, y) }
                if (m.points.size == 1) c.drawPoint(m.points[0].first, m.points[0].second, line) else c.drawPath(p, line)
            }
            is Mark.Ruler -> {
                c.drawLine(m.ax, m.ay, m.bx, m.by, line)
                val len = hypot(m.bx - m.ax, m.by - m.ay).coerceAtLeast(1f)
                val nx = -(m.by - m.ay) / len * u * 3f // ticks across the line at both ends
                val ny = (m.bx - m.ax) / len * u * 3f
                c.drawLine(m.ax - nx, m.ay - ny, m.ax + nx, m.ay + ny, line)
                c.drawLine(m.bx - nx, m.by - ny, m.bx + nx, m.by + ny, line)
                if (m.label.isNotBlank()) tag(c, m.label, (m.ax + m.bx) / 2, (m.ay + m.by) / 2 - u * 4f, u)
            }
            is Mark.Label -> tag(c, m.text, m.x, m.y, u)
        }
    }

    /** Red text on a white box, readable on any photo. */
    private fun tag(c: Canvas, text: String, x: Float, y: Float, u: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = RED; textSize = u * 7f; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
        val w = p.measureText(text)
        val box = RectF(x - w / 2 - u * 1.5f, y - p.textSize, x + w / 2 + u * 1.5f, y + u * 2f)
        c.drawRoundRect(box, u, u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = 230 })
        c.drawText(text, x, y, p)
    }

    /** The marked-up copy: the base image with [marks] drawn in. */
    fun flatten(base: Bitmap, marks: List<Mark>): Bitmap {
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        draw(Canvas(out), marks, out.width, out.height)
        return out
    }
}
