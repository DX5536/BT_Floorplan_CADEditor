package dev.btcad.app

import android.util.Log
import dev.btcad.measure.Project
import dev.btcad.measure.ProjectCodec
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Project autosave (F-14). One project per *version* of a plan, keyed by a hash of the DXF bytes, in app storage:
 *
 * - `<key>.dxf`: a private copy of the source, so the project reopens after the app was killed even when the
 *   picker's permission is gone. The user's file is never written (CLAUDE.md rule 4).
 * - `<key>.btcad`: the session ([ProjectCodec]), replaced atomically (write temp, then rename).
 * - `last`: key and file name of the plan to reopen on start.
 */
class ProjectStore(private val dir: File) {
    fun keyOf(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).take(12).joinToString("") { "%02x".format(it) }

    fun load(key: String): Project? {
        val f = File(dir, "$key.btcad")
        val text = read(f) ?: return null
        val p = ProjectCodec.decode(text)
        // unreadable (newer format, damage): keep the bytes aside, or the next autosave writes an empty session over them
        if (p == null) f.renameTo(File(dir, "$key.btcad.bad-${System.currentTimeMillis()}"))
        return p?.takeIf { it.sourceHash == key }
    }

    fun save(p: Project) = write(File(dir, "${p.sourceHash}.btcad"), ProjectCodec.encode(p).toByteArray())

    /** Remembers the plan to reopen and keeps a private copy of its bytes. */
    fun remember(key: String, fileName: String, bytes: ByteArray) {
        val copy = File(dir, "$key.dxf")
        if (!copy.exists()) write(copy, bytes)
        write(File(dir, "last"), listOf(key, fileName.replace('\n', ' ')).joinToString("\n").toByteArray())
    }

    /** The plan that was open last: file name and bytes. Its session, if saved, loads by key like any other. */
    fun last(): Pair<String, ByteArray>? {
        val lines = read(File(dir, "last"))?.lines() ?: return null
        val key = lines.firstOrNull()?.trim().orEmpty()
        val bytes = File(dir, "$key.dxf").takeIf { key.isNotEmpty() && it.exists() }?.readBytes() ?: return null
        return (lines.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "plan.dxf") to bytes
    }

    fun forgetLast() { File(dir, "last").delete() }

    /** Photos of a project (F-33): `<id>.jpg` originals and `<id>_marked.jpg` markup copies. */
    fun photoDir(key: String): File = File(dir, "$key-photos")

    private fun read(f: File): String? = try {
        if (f.exists()) f.readText() else null
    } catch (e: IOException) {
        Log.e("ProjectStore", "cannot read ${f.name}", e); null
    }

    private fun write(f: File, bytes: ByteArray) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        try {
            f.parentFile?.mkdirs() // the folder can vanish (e.g. "clear storage" while running)
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (e: IOException) {
            Log.e("ProjectStore", "cannot save ${f.name}", e) // disk full: keep measuring, the reading log still has every value
        }
    }
}
