package com.aszs111.durj.data

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.StatFs
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FileItem(
    val id: Long,
    val path: String,
    val name: String,
    val size: Long,
    val date: Long,
    val ext: String,
    val cat: String,
) {
    val file: File get() = File(path)
}

data class Root(val path: String, val label: String)

object Cats {
    val map = linkedMapOf(
        "صور" to setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg", "tif", "tiff"),
        "فيديو" to setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v", "wmv"),
        "صوت" to setOf("mp3", "m4a", "wav", "aac", "ogg", "opus", "flac", "amr", "wma"),
        "مستندات" to setOf("pdf", "doc", "docx", "txt", "rtf", "odt", "xls", "xlsx", "csv", "ppt", "pptx", "epub", "md"),
        "أرشيف" to setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz"),
        "تطبيقات" to setOf("apk", "apks", "xapk", "aab"),
        "أكواد" to setOf("kt", "kts", "java", "js", "ts", "html", "htm", "css", "py", "xml", "gradle", "json", "swift", "dart", "php", "sh", "yml", "yaml"),
    )
    val all = map.keys.toList() + "أخرى"
    fun of(ext: String): String = map.entries.firstOrNull { ext in it.value }?.key ?: "أخرى"
}

object Fmt {
    fun size(b: Long): String {
        if (b < 1024) return "$b B"
        var v = b.toDouble(); var i = -1
        val u = arrayOf("KB", "MB", "GB", "TB")
        do { v /= 1024; i++ } while (v >= 1024 && i < 3)
        return if (v < 10) String.format(Locale.US, "%.1f %s", v, u[i]) else String.format(Locale.US, "%.0f %s", v, u[i])
    }
    private val df = SimpleDateFormat("d MMM yyyy", Locale("ar"))
    fun date(t: Long): String = df.format(Date(t)).replace(Regex("[٠-٩]")) { (it.value[0] - '٠').toString() }
}

object Storage {
    const val TRASH = ".durj_trash"

    fun roots(ctx: Context): List<Root> {
        val list = mutableListOf(Root(Environment.getExternalStorageDirectory().absolutePath, "ذاكرة الجوال"))
        ctx.getExternalFilesDirs(null).drop(1).filterNotNull().forEach { d ->
            val p = d.absolutePath.substringBefore("/Android/")
            if (list.none { it.path == p }) list += Root(p, "بطاقة الذاكرة")
        }
        return list
    }

    fun rootOf(ctx: Context, path: String): String =
        roots(ctx).map { it.path }.filter { path.startsWith(it) }.maxByOrNull { it.length }
            ?: Environment.getExternalStorageDirectory().absolutePath

    fun extOf(name: String) = if (name.contains('.')) name.substringAfterLast('.').lowercase() else ""

    fun item(f: File, id: Long): FileItem {
        val ext = extOf(f.name)
        return FileItem(id, f.absolutePath, f.name, f.length(), f.lastModified(), ext, Cats.of(ext))
    }

    /** Walks every storage root. Skips Android/data, Android/obb and the app's trash. */
    fun scan(ctx: Context, onProgress: (Int) -> Unit): List<FileItem> {
        val out = ArrayList<FileItem>(20000)
        var id = 0L
        fun walk(dir: File, depth: Int) {
            if (depth > 40) return
            val kids = dir.listFiles() ?: return
            for (k in kids) {
                if (k.isDirectory) {
                    val p = k.absolutePath
                    if (p.endsWith("/Android/data") || p.endsWith("/Android/obb") || k.name == TRASH) continue
                    walk(k, depth + 1)
                } else {
                    out += item(k, id++)
                    if (out.size % 1000 == 0) onProgress(out.size)
                }
            }
        }
        roots(ctx).forEach { walk(File(it.path), 0) }
        onProgress(out.size)
        return out
    }

    fun mime(f: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(extOf(f.name)) ?: "*/*"

    fun rescan(ctx: Context, paths: List<String>) {
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null, null)
    }

    fun freeSpace(path: String): Pair<Long, Long> = try {
        val s = StatFs(path); Pair(s.availableBytes, s.totalBytes)
    } catch (e: Exception) { Pair(0L, 0L) }

    /** Moves a file, falling back to copy+delete across volumes. */
    fun move(src: File, dst: File): Boolean {
        dst.parentFile?.mkdirs()
        if (src.renameTo(dst)) return true
        return try {
            src.inputStream().use { i -> dst.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
            dst.setLastModified(src.lastModified())
            src.delete()
        } catch (e: Exception) { dst.delete(); false }
    }

    fun uniqueTarget(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var n = 2
        while (f.exists()) { f = File(dir, "$base ($n)$ext"); n++ }
        return f
    }
}

/** Recycle bin kept at the root of each volume: <root>/.durj_trash with index.json */
object Trash {
    data class Entry(val stored: String, val original: String, val time: Long, val size: Long)

    private fun dir(root: String) = File(root, Storage.TRASH).apply { mkdirs(); File(this, ".nomedia").createNewFile() }
    private fun index(root: String) = File(dir(root), "index.json")

    private fun read(root: String): MutableList<Entry> {
        val f = index(root)
        if (!f.exists()) return mutableListOf()
        return try {
            val a = JSONArray(f.readText())
            MutableList(a.length()) { i ->
                val o = a.getJSONObject(i)
                Entry(o.getString("s"), o.getString("o"), o.getLong("t"), o.optLong("z"))
            }
        } catch (e: Exception) { mutableListOf() }
    }

    private fun write(root: String, list: List<Entry>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("s", it.stored).put("o", it.original).put("t", it.time).put("z", it.size)) }
        index(root).writeText(a.toString())
    }

    @Synchronized
    fun put(ctx: Context, files: List<File>): Int {
        var ok = 0
        files.groupBy { Storage.rootOf(ctx, it.absolutePath) }.forEach { (root, fs) ->
            val list = read(root)
            fs.forEach { f ->
                val target = Storage.uniqueTarget(dir(root), "${System.currentTimeMillis()}_${f.name}")
                val size = f.length()
                if (Storage.move(f, target)) {
                    list += Entry(target.absolutePath, f.absolutePath, System.currentTimeMillis(), size); ok++
                }
            }
            write(root, list)
        }
        Storage.rescan(ctx, files.map { it.absolutePath })
        return ok
    }

    fun list(ctx: Context): List<Entry> =
        Storage.roots(ctx).flatMap { read(it.path) }.filter { File(it.stored).exists() }.sortedByDescending { it.time }

    @Synchronized
    fun restore(ctx: Context, entries: List<Entry>): Int {
        var ok = 0
        entries.groupBy { Storage.rootOf(ctx, it.stored) }.forEach { (root, es) ->
            val list = read(root)
            es.forEach { e ->
                val orig = File(e.original)
                val target = if (orig.exists()) Storage.uniqueTarget(orig.parentFile!!, orig.name) else orig
                if (Storage.move(File(e.stored), target)) { list.removeAll { it.stored == e.stored }; ok++ }
            }
            write(root, list)
        }
        Storage.rescan(ctx, entries.map { it.original })
        return ok
    }

    @Synchronized
    fun purge(ctx: Context, entries: List<Entry>): Int {
        var ok = 0
        entries.groupBy { Storage.rootOf(ctx, it.stored) }.forEach { (root, es) ->
            val list = read(root)
            es.forEach { e -> if (File(e.stored).delete()) ok++; list.removeAll { it.stored == e.stored } }
            write(root, list)
        }
        return ok
    }
}
