package com.aszs111.durj.cloud

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.aszs111.durj.data.Cats
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Storage
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

enum class Src(val label: String, val idBase: Long) { DROPBOX("Dropbox", 1_000_000_000_000L), DRIVE("Google Drive", 2_000_000_000_000L) }

/** A cloud file shown with the same rows as local files; ref = Dropbox path_lower or Drive file id. */
data class CloudFile(val item: FileItem, val src: Src, val ref: String, val hash: String?, val link: String?, val mime: String? = null) {
    /** Google Docs/Sheets/My Maps… have no file to download: they open in Google's own app. */
    val isGoogleNative get() = mime?.startsWith("application/vnd.google-apps.") == true
}

object CloudPrefs {
    private fun p(c: Context) = c.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    fun dbxKey(c: Context) = p(c).getString("dbx_key", "") ?: ""
    fun setDbxKey(c: Context, k: String) = p(c).edit().putString("dbx_key", k.trim()).apply()
    fun dbxRefresh(c: Context) = p(c).getString("dbx_refresh", "") ?: ""
    fun dbxConnected(c: Context) = dbxRefresh(c).isNotBlank()
    fun driveConnected(c: Context) = p(c).getBoolean("drive_on", false)
    fun setDrive(c: Context, on: Boolean) = p(c).edit().putBoolean("drive_on", on).apply()
    internal fun put(c: Context, k: String, v: String) = p(c).edit().putString(k, v).apply()
    internal fun get(c: Context, k: String) = p(c).getString(k, "") ?: ""
    internal fun putLong(c: Context, k: String, v: Long) = p(c).edit().putLong(k, v).apply()
    internal fun getLong(c: Context, k: String) = p(c).getLong(k, 0L)
    fun disconnect(c: Context, s: Src) {
        if (s == Src.DROPBOX) p(c).edit().remove("dbx_refresh").remove("dbx_access").apply() else setDrive(c, false)
        CloudSync.clear(c, s)
    }
}

object Http {
    class HttpError(val code: Int, msg: String) : RuntimeException(msg)

    fun call(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null): String {
        val c = open(method, url, headers)
        if (body != null) { c.doOutput = true; c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
        return read(c)
    }

    fun stream(method: String, url: String, headers: Map<String, String>, input: InputStream, length: Long, onBytes: (Long) -> Unit = {}): HttpURLConnection {
        val c = open(method, url, headers)
        c.doOutput = true; c.setFixedLengthStreamingMode(length)
        c.outputStream.use { o ->
            val buf = ByteArray(1 shl 16); var sent = 0L
            while (true) { val n = input.read(buf); if (n <= 0) break; o.write(buf, 0, n); sent += n; onBytes(sent) }
        }
        return c
    }

    fun open(method: String, url: String, headers: Map<String, String>): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 20000; c.readTimeout = 120000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        return c
    }

    fun read(c: HttpURLConnection): String {
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw HttpError(code, "HTTP $code: ${txt.take(300)}")
        return txt
    }

    fun download(c: HttpURLConnection, dest: File) {
        val code = c.responseCode
        if (code !in 200..299) throw HttpError(code, "HTTP $code: " + (c.errorStream?.bufferedReader()?.readText()?.take(300) ?: ""))
        dest.parentFile?.mkdirs()
        c.inputStream.use { i -> dest.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
    }

    fun form(vararg kv: Pair<String, String>) = kv.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }.toByteArray()
}

private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
private fun isoTime(s: String?): Long = try { iso.parse(s?.take(19) ?: "")?.time ?: 0L } catch (e: Exception) { 0L }

private fun mkItem(src: Src, n: Int, name: String, path: String, size: Long, date: Long): FileItem {
    val ext = Storage.extOf(name)
    return FileItem(src.idBase + n, path, name, size, date, ext, Cats.of(ext))
}

/** Dropbox needs non-ASCII (Arabic) characters escaped in the Dropbox-API-Arg header. */
private fun asciiJson(o: JSONObject): String = buildString {
    o.toString().forEach { ch -> if (ch.code < 128) append(ch) else append("\\u%04x".format(ch.code)) }
}

// ======================= Dropbox =======================
object Dropbox {
    const val PORT = 53682
    const val REDIRECT = "http://localhost:$PORT/dropbox"

    private fun b64url(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    /** OAuth with PKCE. A small local server catches the redirect, so no secret is stored in the app. */
    suspend fun connect(activity: Activity) {
        val key = CloudPrefs.dbxKey(activity)
        require(key.isNotBlank()) { "أدخل App key لتطبيق Dropbox أولًا" }
        val verifier = b64url(ByteArray(48).also { SecureRandom().nextBytes(it) })
        val challenge = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val got = CompletableDeferred<String>()
        val server = object : NanoHTTPD("127.0.0.1", PORT) {
            override fun serve(s: IHTTPSession): Response {
                val code = s.parameters["code"]?.firstOrNull()
                val err = s.parameters["error_description"]?.firstOrNull() ?: s.parameters["error"]?.firstOrNull()
                if (code != null) got.complete(code) else if (err != null) got.completeExceptionally(RuntimeException(err))
                return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8",
                    "<html dir=rtl><body style='font-size:28px;text-align:center;padding-top:80px'>" +
                        (if (code != null) "تم ربط Dropbox ✔<br>ارجع إلى تطبيق دُرج" else "لم يتم الربط: ${err ?: ""}") + "</body></html>")
            }
        }
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
        try {
            val url = "https://www.dropbox.com/oauth2/authorize?client_id=$key&response_type=code&token_access_type=offline" +
                "&code_challenge=$challenge&code_challenge_method=S256&redirect_uri=" + URLEncoder.encode(REDIRECT, "UTF-8")
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            val code = withTimeout(300_000) { got.await() }
            // let the browser receive the "connected" page before the server stops
            kotlinx.coroutines.delay(1500)
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { JSONObject(Http.call("POST", "https://api.dropboxapi.com/oauth2/token",
                mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                Http.form("code" to code, "grant_type" to "authorization_code", "client_id" to key, "code_verifier" to verifier, "redirect_uri" to REDIRECT))) }
            CloudPrefs.put(activity, "dbx_refresh", res.getString("refresh_token"))
            CloudPrefs.put(activity, "dbx_access", res.getString("access_token"))
            CloudPrefs.putLong(activity, "dbx_exp", System.currentTimeMillis() + res.optLong("expires_in", 14400) * 1000 - 60_000)
        } finally { server.stop() }
    }

    fun token(c: Context): String {
        if (System.currentTimeMillis() < CloudPrefs.getLong(c, "dbx_exp") && CloudPrefs.get(c, "dbx_access").isNotBlank()) return CloudPrefs.get(c, "dbx_access")
        val res = JSONObject(Http.call("POST", "https://api.dropboxapi.com/oauth2/token", mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            Http.form("grant_type" to "refresh_token", "refresh_token" to CloudPrefs.dbxRefresh(c), "client_id" to CloudPrefs.dbxKey(c))))
        CloudPrefs.put(c, "dbx_access", res.getString("access_token"))
        CloudPrefs.putLong(c, "dbx_exp", System.currentTimeMillis() + res.optLong("expires_in", 14400) * 1000 - 60_000)
        return res.getString("access_token")
    }

    internal fun api(c: Context, endpoint: String, body: JSONObject): JSONObject =
        JSONObject(Http.call("POST", "https://api.dropboxapi.com/2/$endpoint",
            mapOf("Authorization" to "Bearer ${token(c)}", "Content-Type" to "application/json"), body.toString().toByteArray()))

    fun account(c: Context): String = try {
        JSONObject(Http.call("POST", "https://api.dropboxapi.com/2/users/get_current_account", mapOf("Authorization" to "Bearer ${token(c)}")))
            .optString("email")
    } catch (e: Exception) { "" }

    fun listAll(c: Context, progress: (Int) -> Unit): List<CloudFile> {
        val out = ArrayList<CloudFile>()
        var r = api(c, "files/list_folder", JSONObject().put("path", "").put("recursive", true).put("limit", 2000))
        while (true) {
            val e = r.getJSONArray("entries")
            for (i in 0 until e.length()) {
                val o = e.getJSONObject(i)
                if (o.optString(".tag") != "file") continue
                val it = mkItem(Src.DROPBOX, out.size, o.getString("name"), o.optString("path_display"), o.optLong("size"), isoTime(o.optString("server_modified")))
                out += CloudFile(it, Src.DROPBOX, o.optString("path_lower"), o.optString("content_hash").ifBlank { null }, null)
            }
            progress(out.size)
            if (!r.optBoolean("has_more")) break
            r = api(c, "files/list_folder/continue", JSONObject().put("cursor", r.getString("cursor")))
        }
        return out
    }

    /** Goes to Dropbox's own "Deleted files" (recoverable there). */
    fun delete(c: Context, ref: String) { api(c, "files/delete_v2", JSONObject().put("path", ref)) }

    fun download(c: Context, ref: String, dest: File) {
        val conn = Http.open("POST", "https://content.dropboxapi.com/2/files/download",
            mapOf("Authorization" to "Bearer ${token(c)}", "Dropbox-API-Arg" to asciiJson(JSONObject().put("path", ref))))
        Http.download(conn, dest)
    }

    fun upload(c: Context, f: File, folder: String, onBytes: (Long) -> Unit) {
        val target = "/" + folder.trim('/') + "/" + f.name
        val auth = "Bearer ${token(c)}"
        val chunk = 8L shl 20
        if (f.length() <= 140L shl 20) {
            f.inputStream().use { input ->
                Http.read(Http.stream("POST", "https://content.dropboxapi.com/2/files/upload",
                    mapOf("Authorization" to auth, "Content-Type" to "application/octet-stream",
                        "Dropbox-API-Arg" to asciiJson(JSONObject().put("path", target).put("mode", "add").put("autorename", true))), input, f.length(), onBytes))
            }
            return
        }
        f.inputStream().use { input ->
            fun part(n: Long): ByteArray { val b = ByteArray(n.toInt()); var r = 0; while (r < b.size) { val k = input.read(b, r, b.size - r); if (k <= 0) break; r += k }; return b }
            val first = part(chunk)
            val sid = JSONObject(Http.call("POST", "https://content.dropboxapi.com/2/files/upload_session/start",
                mapOf("Authorization" to auth, "Content-Type" to "application/octet-stream", "Dropbox-API-Arg" to "{}"), first)).getString("session_id")
            var off = first.size.toLong(); onBytes(off)
            while (f.length() - off > chunk) {
                val b = part(chunk)
                Http.call("POST", "https://content.dropboxapi.com/2/files/upload_session/append_v2",
                    mapOf("Authorization" to auth, "Content-Type" to "application/octet-stream",
                        "Dropbox-API-Arg" to JSONObject().put("cursor", JSONObject().put("session_id", sid).put("offset", off)).toString()), b)
                off += b.size; onBytes(off)
            }
            val last = part(f.length() - off)
            Http.call("POST", "https://content.dropboxapi.com/2/files/upload_session/finish",
                mapOf("Authorization" to auth, "Content-Type" to "application/octet-stream",
                    "Dropbox-API-Arg" to asciiJson(JSONObject().put("cursor", JSONObject().put("session_id", sid).put("offset", off))
                        .put("commit", JSONObject().put("path", target).put("mode", "add").put("autorename", true)))), last)
            onBytes(f.length())
        }
    }
}

// ======================= Google Drive =======================
object Drive {
    const val SCOPE = "https://www.googleapis.com/auth/drive"
    internal const val FOLDER = "application/vnd.google-apps.folder"

    fun request(): AuthorizationRequest = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    /** Returns the result; if it hasResolution(), the UI must launch its pendingIntent. */
    fun authorize(activity: Activity) = Identity.getAuthorizationClient(activity).authorize(request())

    fun resultFromIntent(c: Context, data: Intent?): AuthorizationResult = Identity.getAuthorizationClient(c).getAuthorizationResultFromIntent(data)

    /** Silent token (works after the user granted access once). */
    fun token(c: Context): String {
        val r = Tasks.await(Identity.getAuthorizationClient(c).authorize(request()), 30, TimeUnit.SECONDS)
        if (r.hasResolution() || r.accessToken == null) { CloudPrefs.setDrive(c, false); throw RuntimeException("انتهت صلاحية ربط Google Drive، اربطه من جديد") }
        return r.accessToken!!
    }

    internal fun h(c: Context) = mapOf("Authorization" to "Bearer ${token(c)}")

    fun listAll(c: Context, progress: (Int) -> Unit): List<CloudFile> {
        val headers = h(c)
        data class Raw(val id: String, val name: String, val mime: String, val size: Long, val date: Long, val md5: String?, val parent: String?, val link: String?)
        val raws = ArrayList<Raw>()
        var page: String? = null
        do {
            val url = "https://www.googleapis.com/drive/v3/files?pageSize=1000&q=" + URLEncoder.encode("trashed=false and 'me' in owners", "UTF-8") +
                "&fields=" + URLEncoder.encode("nextPageToken,files(id,name,mimeType,size,modifiedTime,md5Checksum,parents,webViewLink)", "UTF-8") +
                (page?.let { "&pageToken=" + URLEncoder.encode(it, "UTF-8") } ?: "")
            val r = JSONObject(Http.call("GET", url, headers))
            val a = r.optJSONArray("files") ?: JSONArray()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                raws += Raw(o.getString("id"), o.optString("name"), o.optString("mimeType"), o.optString("size", "0").toLongOrNull() ?: 0L,
                    isoTime(o.optString("modifiedTime")), o.optString("md5Checksum").ifBlank { null },
                    o.optJSONArray("parents")?.optString(0), o.optString("webViewLink").ifBlank { null })
            }
            progress(raws.size)
            page = r.optString("nextPageToken").ifBlank { null }
        } while (page != null)
        val folders = raws.filter { it.mime == FOLDER }.associateBy { it.id }
        fun pathOf(p: String?, depth: Int = 0): String {
            val f = p?.let { folders[it] } ?: return ""
            return if (depth > 30) f.name else pathOf(f.parent, depth + 1) + "/" + f.name
        }
        val native = mapOf("document" to "DOC", "spreadsheet" to "SHEET", "presentation" to "SLIDES", "map" to "MAP", "form" to "FORM",
            "drawing" to "DRAW", "shortcut" to "LINK", "site" to "SITE", "script" to "SCRIPT", "jam" to "JAM")
        return raws.filter { it.mime != FOLDER }.mapIndexed { n, r ->
            var item = mkItem(Src.DRIVE, n, r.name, pathOf(r.parent) + "/" + r.name, r.size, r.date)
            if (r.mime.startsWith("application/vnd.google-apps.")) {
                val kind = r.mime.substringAfterLast('.')
                item = item.copy(ext = (native[kind] ?: kind.uppercase()).lowercase(), cat = "مستندات")
            }
            CloudFile(item, Src.DRIVE, r.id, r.md5, r.link ?: "https://drive.google.com/open?id=${r.id}", r.mime)
        }
    }

    /** Moves to Drive's trash (recoverable there for 30 days). */
    fun delete(c: Context, id: String) {
        Http.call("POST", "https://www.googleapis.com/drive/v3/files/$id",
            h(c) + mapOf("X-HTTP-Method-Override" to "PATCH", "Content-Type" to "application/json"), "{\"trashed\":true}".toByteArray())
    }

    fun download(c: Context, id: String, dest: File) {
        Http.download(Http.open("GET", "https://www.googleapis.com/drive/v3/files/$id?alt=media", h(c)), dest)
    }

    private fun folderId(c: Context, name: String): String {
        val q = "name = '${name.replace("'", "\\'")}' and mimeType = '$FOLDER' and trashed = false and 'root' in parents"
        val r = JSONObject(Http.call("GET", "https://www.googleapis.com/drive/v3/files?fields=files(id)&q=" + URLEncoder.encode(q, "UTF-8"), h(c)))
        r.optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }?.let { return it }
        return JSONObject(Http.call("POST", "https://www.googleapis.com/drive/v3/files", h(c) + ("Content-Type" to "application/json"),
            JSONObject().put("name", name).put("mimeType", FOLDER).toString().toByteArray())).getString("id")
    }

    fun upload(c: Context, f: File, folder: String, onBytes: (Long) -> Unit) {
        val parent = folderId(c, folder.trim('/').ifBlank { "دُرج" })
        val start = Http.open("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable",
            h(c) + mapOf("Content-Type" to "application/json; charset=UTF-8", "X-Upload-Content-Length" to f.length().toString()))
        start.doOutput = true
        start.outputStream.use { it.write(JSONObject().put("name", f.name).put("parents", JSONArray().put(parent)).toString().toByteArray()) }
        if (start.responseCode !in 200..299) throw RuntimeException("Drive: ${start.responseCode}")
        val loc = start.getHeaderField("Location") ?: throw RuntimeException("Drive: no upload URL")
        f.inputStream().use { Http.read(Http.stream("PUT", loc, mapOf("Content-Type" to Storage.mime(f)), it, f.length(), onBytes)) }
    }
}

object Cloud {
    fun list(c: Context, s: Src, p: (Int) -> Unit) = CloudSync.sync(c, s, false, p)
    fun delete(c: Context, f: CloudFile) = if (f.src == Src.DROPBOX) Dropbox.delete(c, f.ref) else Drive.delete(c, f.ref)
    fun download(c: Context, f: CloudFile, dest: File) = if (f.src == Src.DROPBOX) Dropbox.download(c, f.ref, dest) else Drive.download(c, f.ref, dest)
    fun upload(c: Context, s: Src, f: File, folder: String, p: (Long) -> Unit) = if (s == Src.DROPBOX) Dropbox.upload(c, f, folder, p) else Drive.upload(c, f, folder, p)
    fun connected(c: Context, s: Src) = if (s == Src.DROPBOX) CloudPrefs.dbxConnected(c) else CloudPrefs.driveConnected(c)

    /** Exact duplicates inside one cloud, using the hashes the cloud already computed (nothing is downloaded). */
    fun dupGroups(files: List<CloudFile>, byName: Boolean): List<List<CloudFile>> =
        if (byName) files.filter { it.item.size > 0 }.groupBy { it.item.name.lowercase() + "|" + it.item.size }.values.filter { it.size > 1 }
        else files.filter { it.hash != null && it.item.size > 0 }.groupBy { it.hash!! }.values.filter { it.size > 1 }

    /** Local files that already have a copy (same name and size) in the cloud. */
    fun backedUp(local: List<FileItem>, cloud: List<CloudFile>): List<FileItem> {
        val keys = cloud.map { it.item.name.lowercase() + "|" + it.item.size }.toHashSet()
        return local.filter { it.size > 0 && (it.name.lowercase() + "|" + it.size) in keys }
    }
}


// ======================= saved lists + "what changed since last time" =======================
/**
 * Keeps each cloud's file list on the phone. Next time only the changes are asked for:
 * Dropbox gives a cursor (list_folder/continue), Google Drive a page token (changes API).
 */
object CloudSync {
    class State(val token: String, val recs: HashMap<String, JSONArray>)

    private fun file(c: Context, s: Src) = File(c.filesDir, "cloud_${s.name.lowercase()}.json")
    private fun stableId(s: Src, ref: String) = s.idBase + (ref.hashCode().toLong() and 0xffffffffL)

    fun load(c: Context, s: Src): State? = try {
        val o = JSONObject(file(c, s).readText()); val r = o.getJSONObject("r")
        val m = HashMap<String, JSONArray>(r.length() * 2)
        r.keys().forEach { m[it] = r.getJSONArray(it) }
        State(o.getString("t"), m)
    } catch (e: Exception) { null }

    private fun save(c: Context, s: Src, st: State) {
        val r = JSONObject(); st.recs.forEach { (k, v) -> r.put(k, v) }
        val tmp = File(c.filesDir, "cloud_tmp.json")
        tmp.writeText(JSONObject().put("t", st.token).put("r", r).toString()); tmp.renameTo(file(c, s))
    }

    fun clear(c: Context, s: Src) { file(c, s).delete() }

    /** The saved list, without any network call (null if none yet). */
    fun cached(c: Context, s: Src): List<CloudFile>? = load(c, s)?.let { build(s, it) }

    fun sync(c: Context, s: Src, full: Boolean, progress: (Int) -> Unit): List<CloudFile> {
        val old = if (full) null else load(c, s)
        val st = if (s == Src.DROPBOX) dropbox(c, old, progress) else drive(c, old, progress)
        save(c, s, st)
        return build(s, st)
    }

    private fun item(s: Src, ref: String, name: String, path: String, size: Long, date: Long): FileItem {
        val ext = Storage.extOf(name)
        return FileItem(stableId(s, ref), path, name, size, date, ext, Cats.of(ext))
    }

    // ---- Dropbox: rec = [path_display, name, size, date, hash] keyed by path_lower
    private fun dropbox(c: Context, old: State?, progress: (Int) -> Unit): State {
        val recs = old?.recs ?: HashMap()
        var r = if (old == null) Dropbox.api(c, "files/list_folder", JSONObject().put("path", "").put("recursive", true).put("limit", 2000))
        else try { Dropbox.api(c, "files/list_folder/continue", JSONObject().put("cursor", old.token)) }
        catch (e: Http.HttpError) { if (e.code == 409) return dropbox(c, null, progress) else throw e }
        while (true) {
            val e = r.getJSONArray("entries")
            for (i in 0 until e.length()) {
                val o = e.getJSONObject(i); val pl = o.optString("path_lower")
                when (o.optString(".tag")) {
                    "file" -> recs[pl] = JSONArray().put(o.optString("path_display")).put(o.getString("name")).put(o.optLong("size"))
                        .put(isoTime(o.optString("server_modified"))).put(o.optString("content_hash"))
                    "deleted" -> { recs.remove(pl); val pre = "$pl/"; recs.keys.removeAll { it.startsWith(pre) } }
                }
            }
            progress(recs.size)
            if (!r.optBoolean("has_more")) break
            r = Dropbox.api(c, "files/list_folder/continue", JSONObject().put("cursor", r.getString("cursor")))
        }
        return State(r.getString("cursor"), recs)
    }

    // ---- Google Drive: rec = [name, mime, size, date, md5, parent, link] keyed by file id
    private const val FIELDS = "id,name,mimeType,size,modifiedTime,md5Checksum,parents,webViewLink"
    private fun rec(o: JSONObject) = JSONArray().put(o.optString("name")).put(o.optString("mimeType"))
        .put(o.optString("size", "0").toLongOrNull() ?: 0L).put(isoTime(o.optString("modifiedTime"))).put(o.optString("md5Checksum"))
        .put(o.optJSONArray("parents")?.optString(0) ?: "").put(o.optString("webViewLink"))

    private fun drive(c: Context, old: State?, progress: (Int) -> Unit): State {
        val h = Drive.h(c)
        if (old == null) {
            val token = JSONObject(Http.call("GET", "https://www.googleapis.com/drive/v3/changes/startPageToken", h)).getString("startPageToken")
            val recs = HashMap<String, JSONArray>()
            var page: String? = null
            do {
                val url = "https://www.googleapis.com/drive/v3/files?pageSize=1000&q=" + URLEncoder.encode("trashed=false and 'me' in owners", "UTF-8") +
                    "&fields=" + URLEncoder.encode("nextPageToken,files($FIELDS)", "UTF-8") + (page?.let { "&pageToken=" + URLEncoder.encode(it, "UTF-8") } ?: "")
                val r = JSONObject(Http.call("GET", url, h))
                val a = r.optJSONArray("files") ?: JSONArray()
                for (i in 0 until a.length()) { val o = a.getJSONObject(i); recs[o.getString("id")] = rec(o) }
                progress(recs.size)
                page = r.optString("nextPageToken").ifBlank { null }
            } while (page != null)
            return State(token, recs)
        }
        val recs = old.recs
        var token = old.token
        while (true) {
            val url = "https://www.googleapis.com/drive/v3/changes?pageSize=1000&includeRemoved=true&spaces=drive&pageToken=" + URLEncoder.encode(token, "UTF-8") +
                "&fields=" + URLEncoder.encode("nextPageToken,newStartPageToken,changes(fileId,removed,file($FIELDS,trashed,ownedByMe))", "UTF-8")
            val r = try { JSONObject(Http.call("GET", url, h)) } catch (e: Http.HttpError) {
                if (e.code == 404 || e.code == 410 || e.code == 400) return drive(c, null, progress) else throw e
            }
            val a = r.optJSONArray("changes") ?: JSONArray()
            for (i in 0 until a.length()) {
                val ch = a.getJSONObject(i); val id = ch.optString("fileId"); val f = ch.optJSONObject("file")
                if (ch.optBoolean("removed") || f == null || f.optBoolean("trashed") || !f.optBoolean("ownedByMe", true)) recs.remove(id)
                else recs[id] = rec(f)
            }
            progress(recs.size)
            val next = r.optString("nextPageToken")
            if (next.isBlank()) { token = r.optString("newStartPageToken").ifBlank { token }; break } else token = next
        }
        return State(token, recs)
    }

    private val NATIVE = mapOf("document" to "doc", "spreadsheet" to "sheet", "presentation" to "slides", "map" to "map", "form" to "form",
        "drawing" to "draw", "shortcut" to "link", "site" to "site", "script" to "script", "jam" to "jam")

    private fun build(s: Src, st: State): List<CloudFile> {
        if (s == Src.DROPBOX) return st.recs.map { (pl, a) ->
            CloudFile(item(s, pl, a.getString(1), a.getString(0), a.optLong(2), a.optLong(3)), s, pl, a.optString(4).ifBlank { null }, null)
        }
        val folders = st.recs.filter { it.value.optString(1) == Drive.FOLDER }
        val memo = HashMap<String, String>()
        fun pathOf(id: String?, depth: Int = 0): String {
            if (id.isNullOrBlank()) return ""
            memo[id]?.let { return it }
            val f = folders[id] ?: return ""
            val p = (if (depth > 30) "" else pathOf(f.optString(5), depth + 1)) + "/" + f.optString(0)
            memo[id] = p; return p
        }
        return st.recs.filter { it.value.optString(1) != Drive.FOLDER }.map { (id, a) ->
            val name = a.optString(0); val mime = a.optString(1)
            var it = item(s, id, name, pathOf(a.optString(5)) + "/" + name, a.optLong(2), a.optLong(3))
            if (mime.startsWith("application/vnd.google-apps.")) {
                val kind = mime.substringAfterLast('.')
                it = it.copy(ext = NATIVE[kind] ?: kind, cat = "مستندات")
            }
            CloudFile(it, s, id, a.optString(4).ifBlank { null }, a.optString(6).ifBlank { "https://drive.google.com/open?id=$id" }, mime)
        }
    }
}
