package com.aszs111.durj.recover

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import com.aszs111.durj.cloud.CloudPrefs
import com.aszs111.durj.cloud.Dropbox
import com.aszs111.durj.cloud.Drive
import com.aszs111.durj.cloud.Http
import com.aszs111.durj.data.Cats
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Storage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** One recoverable item. ref: MediaStore uri / file path / Dropbox path / Drive id. */
data class Lost(val item: FileItem, val ref: String, val note: String = "")

object Recover {
    private var nextId = 5_000_000_000_000L
    private fun id() = nextId++

    private fun mk(name: String, path: String, size: Long, date: Long): FileItem {
        val ext = Storage.extOf(name)
        return FileItem(id(), path, name, size, date, ext, Cats.of(ext))
    }

    // ---------- 1. Android's own trash (Android 11+) ----------
    fun systemTrash(c: Context): List<Lost> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()
        val out = mutableListOf<Lost>()
        val uri = MediaStore.Files.getContentUri("external")
        val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
        @Suppress("DEPRECATION")
        val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_EXPIRES)
        c.contentResolver.query(uri, cols, args, null)?.use { cur ->
            while (cur.moveToNext()) {
                val idv = cur.getLong(0)
                val raw = cur.getString(1) ?: continue
                val name = raw.replace(Regex("^\\.trashed-\\d+-"), "")
                val path = cur.getString(4) ?: name
                val exp = cur.getLong(5)
                val days = if (exp > 0) ((exp * 1000 - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0) else -1
                out += Lost(mk(name, path, cur.getLong(2), cur.getLong(3) * 1000), ContentUris.withAppendedId(uri, idv).toString(),
                    if (days >= 0) "يُحذف نهائيًا بعد $days يوم" else "")
            }
        }
        return out.sortedByDescending { it.item.date }
    }

    /** Asks the user (system dialog) to restore; launch the returned PendingIntent. */
    fun restoreSystemRequest(c: Context, refs: List<String>): PendingIntent? =
        if (Build.VERSION.SDK_INT >= 30) MediaStore.createTrashRequest(c.contentResolver, refs.map { Uri.parse(it) }, false) else null

    // ---------- 2. hidden gallery trash folders & thumbnail caches ----------
    private val HIDDEN = Regex("(?i)/\\.?(trash|globaltrash|recycle|recyclebin|recycle\\.bin|deleted|trashbin|\\.thumbnails|thumbnails|\\.thumbs|thumbs|lost\\+found)[^/]*/")

    fun hidden(files: List<FileItem>): List<Lost> = files.filter { f ->
        HIDDEN.containsMatchIn(f.path) && !f.path.contains("/" + Storage.TRASH + "/") && !f.name.startsWith(".trashed-") &&
            f.size > 2048 && f.name != ".nomedia"
    }.map { f ->
        val kind = sniff(f.file) ?: f.ext
        val isThumb = f.path.contains("thumb", true)
        val shown = if (f.ext.isEmpty() && kind.isNotEmpty()) f.copy(name = f.name + "." + kind, ext = kind, cat = Cats.of(kind)) else f
        Lost(shown, f.path, if (isThumb) "صورة مصغّرة (جودة منخفضة)" else "من سلة مخفية: " + f.path.substringBeforeLast('/').substringAfterLast('/'))
    }.sortedByDescending { it.item.date }

    /** Guesses the type of a file with no extension from its first bytes. */
    fun sniff(f: File): String? = try {
        val b = ByteArray(12); f.inputStream().use { it.read(b) }
        when {
            b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpg"
            b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "png"
            String(b, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> "mp4"
            String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
            String(b, 0, 4, Charsets.ISO_8859_1) == "%PDF" -> "pdf"
            b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() -> "zip"
            String(b, 0, 3, Charsets.ISO_8859_1) == "ID3" -> "mp3"
            else -> null
        }
    } catch (e: Exception) { null }

    /** Copies hidden items to Download/مسترجع (the originals stay where they are). */
    fun restoreHidden(c: Context, items: List<Lost>): Int {
        val dir = File(Environment.getExternalStorageDirectory(), "Download/مسترجع").apply { mkdirs() }
        var n = 0
        items.forEach { l ->
            try {
                val t = Storage.uniqueTarget(dir, l.item.name)
                File(l.ref).copyTo(t); t.setLastModified(l.item.date); n++
            } catch (_: Exception) {}
        }
        Storage.rescan(c, listOf(dir.absolutePath))
        return n
    }

    // ---------- 3. Dropbox deleted files ----------
    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    private fun dbx(c: Context, ep: String, body: JSONObject) = JSONObject(Http.call("POST", "https://api.dropboxapi.com/2/$ep",
        mapOf("Authorization" to "Bearer ${Dropbox.token(c)}", "Content-Type" to "application/json"), body.toString().toByteArray()))

    fun dropboxDeleted(c: Context, progress: (Int) -> Unit): List<Lost> {
        if (!CloudPrefs.dbxConnected(c)) return emptyList()
        val out = mutableListOf<Lost>()
        var r = dbx(c, "files/list_folder", JSONObject().put("path", "").put("recursive", true).put("include_deleted", true).put("limit", 2000))
        while (true) {
            val e = r.getJSONArray("entries")
            for (i in 0 until e.length()) {
                val o = e.getJSONObject(i)
                if (o.optString(".tag") != "deleted") continue
                val name = o.getString("name")
                if (!name.contains('.')) continue // most folders have no extension
                val pl = o.optString("path_lower")
                if (isChecked(c, pl)) {
                    val r = cachedRev(c, pl) ?: continue
                    out += Lost(mk(name, o.optString("path_display"), r.size, r.deleted), pl, "قابل للاسترجاع")
                } else out += Lost(mk(name, o.optString("path_display"), 0, 0), pl)
            }
            progress(out.size)
            if (!r.optBoolean("has_more")) break
            r = dbx(c, "files/list_folder/continue", JSONObject().put("cursor", r.getString("cursor")))
        }
        return out
    }

    /** null = Dropbox no longer keeps this file (past its retention period). Results are cached. */
    data class DbxRev(val rev: String, val size: Long, val deleted: Long)

    private var revCache: MutableMap<String, String>? = null
    private fun revFile(c: Context) = File(c.filesDir, "dbx_revs.json")
    @Synchronized private fun revs(c: Context): MutableMap<String, String> {
        revCache?.let { return it }
        val m = mutableMapOf<String, String>()
        try { val o = JSONObject(revFile(c).readText()); o.keys().forEach { m[it] = o.getString(it) } } catch (_: Exception) {}
        revCache = m; return m
    }
    @Synchronized fun saveRevs(c: Context) { val o = JSONObject(); revs(c).forEach { (k, v) -> o.put(k, v) }; revFile(c).writeText(o.toString()) }

    fun cachedRev(c: Context, path: String): DbxRev? = revs(c)[path]?.let { v ->
        if (v == "-") null else v.split('|').let { DbxRev(it[0], it[1].toLong(), it[2].toLong()) }
    }
    fun isChecked(c: Context, path: String) = revs(c).containsKey(path)

    fun dropboxCheck(c: Context, path: String): DbxRev? {
        var tries = 0
        while (true) {
            try {
                val r = dbx(c, "files/list_revisions", JSONObject().put("path", path).put("mode", "path").put("limit", 1))
                val e = r.optJSONArray("entries")
                val res = if (e == null || e.length() == 0) null else {
                    val o = e.getJSONObject(0)
                    val del = r.optString("server_deleted").ifBlank { o.optString("server_modified") }
                    DbxRev(o.getString("rev"), o.optLong("size"), try { iso.parse(del.take(19))?.time ?: 0L } catch (x: Exception) { 0L })
                }
                synchronized(this) { revs(c)[path] = res?.let { "${it.rev}|${it.size}|${it.deleted}" } ?: "-" }
                return res
            } catch (x: Http.HttpError) {
                if (x.code == 429 && tries++ < 6) { Thread.sleep(3000L * tries); continue }
                if (x.code == 409) { synchronized(this) { revs(c)[path] = "-" }; return null }
                throw x
            }
        }
    }

    private fun revOf(c: Context, path: String): String {
        val r = (if (isChecked(c, path)) cachedRev(c, path) else dropboxCheck(c, path))
            ?: throw RuntimeException("هذا الملف تجاوز مدة الاحتفاظ في Dropbox، ولم يعد قابلًا للعرض ولا للاسترجاع.")
        return r.rev
    }

    fun restoreDropbox(c: Context, items: List<Lost>): Int = items.count { l ->
        try { dbx(c, "files/restore", JSONObject().put("path", l.ref).put("rev", revOf(c, l.ref))); true } catch (e: Exception) { false }
    }

    // ---------- 4. Google Drive trash ----------
    fun driveTrash(c: Context): List<Lost> {
        if (!CloudPrefs.driveConnected(c)) return emptyList()
        val h = mapOf("Authorization" to "Bearer ${Drive.token(c)}")
        val out = mutableListOf<Lost>()
        var page: String? = null
        do {
            val url = "https://www.googleapis.com/drive/v3/files?pageSize=1000&q=" + URLEncoder.encode("trashed=true and 'me' in owners", "UTF-8") +
                "&fields=" + URLEncoder.encode("nextPageToken,files(id,name,mimeType,size,modifiedTime)", "UTF-8") +
                (page?.let { "&pageToken=" + URLEncoder.encode(it, "UTF-8") } ?: "")
            val r = JSONObject(Http.call("GET", url, h))
            val a = r.optJSONArray("files") ?: JSONArray()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                if (o.optString("mimeType") == "application/vnd.google-apps.folder") continue
                val d = try { iso.parse(o.optString("modifiedTime").take(19))?.time ?: 0L } catch (e: Exception) { 0L }
                out += Lost(mk(o.getString("name"), "Google Drive / سلة المهملات", o.optString("size", "0").toLongOrNull() ?: 0L, d), o.getString("id"), "في سلة Google Drive")
            }
            page = r.optString("nextPageToken").ifBlank { null }
        } while (page != null)
        return out.sortedByDescending { it.item.date }
    }

    fun restoreDrive(c: Context, items: List<Lost>): Int {
        val h = mapOf("Authorization" to "Bearer ${Drive.token(c)}", "X-HTTP-Method-Override" to "PATCH", "Content-Type" to "application/json")
        return items.count { l ->
            try { Http.call("POST", "https://www.googleapis.com/drive/v3/files/${l.ref}", h, "{\"trashed\":false}".toByteArray()); true } catch (e: Exception) { false }
        }
    }

    // ---------- preview: get a readable local copy before restoring ----------
    /** Local files are read in place; cloud files are downloaded to the cache. */
    fun previewFile(c: Context, kind: String, l: Lost): File {
        if (kind == "system" || kind == "hidden" || kind == "durj") return File(l.item.path)
        val dest = File(c.cacheDir, "preview/" + kind + "_" + l.item.name)
        if (dest.exists() && dest.length() > 0) return dest
        dest.parentFile?.mkdirs()
        if (kind == "dropbox") Dropbox.download(c, "rev:" + revOf(c, l.ref), dest)
        else Drive.download(c, l.ref, dest)
        return dest
    }
}
