package com.aszs111.durj.data

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Saved index of every folder: its modification time, sub-folders and files.
 * On the next launch only folders whose time changed (something added, removed or renamed in them)
 * are read again; all the others come from the saved index.
 */
object FileIndex {
    class Entry(val name: String, val size: Long, val mtime: Long)
    class Dir(val mtime: Long, val subs: List<String>, val files: List<Entry>)

    private const val MAGIC = 0x44524A31 // "DRJ1"
    private fun file(c: Context) = File(c.filesDir, "index.bin")

    fun load(c: Context): HashMap<String, Dir>? = try {
        DataInputStream(GZIPInputStream(BufferedInputStream(file(c).inputStream(), 1 shl 16))).use { i ->
            if (i.readInt() != MAGIC) return null
            val n = i.readInt()
            val m = HashMap<String, Dir>(n * 2)
            repeat(n) {
                val path = i.readUTF(); val mt = i.readLong()
                val subs = List(i.readInt()) { i.readUTF() }
                val files = List(i.readInt()) { Entry(i.readUTF(), i.readLong(), i.readLong()) }
                m[path] = Dir(mt, subs, files)
            }
            m
        }
    } catch (e: Exception) { null }

    fun save(c: Context, m: Map<String, Dir>) {
        val tmp = File(c.filesDir, "index.tmp")
        try {
            DataOutputStream(GZIPOutputStream(BufferedOutputStream(tmp.outputStream(), 1 shl 16))).use { o ->
                o.writeInt(MAGIC); o.writeInt(m.size)
                for ((path, d) in m) {
                    o.writeUTF(path); o.writeLong(d.mtime)
                    o.writeInt(d.subs.size); d.subs.forEach { o.writeUTF(it) }
                    o.writeInt(d.files.size); d.files.forEach { o.writeUTF(it.name); o.writeLong(it.size); o.writeLong(it.mtime) }
                }
            }
            tmp.renameTo(file(c))
        } catch (e: Exception) { tmp.delete() }
    }

    private fun skip(path: String, name: String) =
        path.endsWith("/Android/data") || path.endsWith("/Android/obb") || name == Storage.TRASH

    /** Returns the new index and how many folders had to be read again. old = null → full read. */
    fun refresh(c: Context, old: Map<String, Dir>?, onProgress: (Int) -> Unit): Pair<HashMap<String, Dir>, Int> {
        val out = HashMap<String, Dir>((old?.size ?: 4096) * 2)
        var reread = 0; var seen = 0
        fun walk(path: String, depth: Int) {
            if (depth > 40) return
            val f = File(path)
            val mt = f.lastModified()
            val cached = old?.get(path)
            val d = if (cached != null && mt != 0L && cached.mtime == mt) cached else {
                reread++
                val kids = f.listFiles() ?: return
                val subs = ArrayList<String>(); val files = ArrayList<Entry>()
                for (k in kids) {
                    if (k.isDirectory) { if (!skip(k.absolutePath, k.name)) subs += k.name }
                    else files += Entry(k.name, k.length(), k.lastModified())
                }
                Dir(mt, subs, files)
            }
            out[path] = d
            seen += d.files.size
            if (out.size % 200 == 0) onProgress(seen)
            for (s in d.subs) walk("$path/$s", depth + 1)
        }
        Storage.roots(c).forEach { walk(it.path, 0) }
        onProgress(seen)
        return out to reread
    }

    /** Turns the index into file items; idFor keeps the same id for the same path between refreshes. */
    fun items(m: Map<String, Dir>, idFor: (String) -> Long): List<FileItem> {
        val out = ArrayList<FileItem>(m.values.sumOf { it.files.size })
        for ((dir, d) in m) for (e in d.files) {
            val p = "$dir/${e.name}"; val ext = Storage.extOf(e.name)
            out += FileItem(idFor(p), p, e.name, e.size, e.mtime, ext, Cats.of(ext))
        }
        return out
    }
}
