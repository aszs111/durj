package com.aszs111.durj.transfer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.aszs111.durj.data.Storage
import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLEncoder

object Share {
    fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    private fun intent(ctx: Context, files: List<File>): Intent {
        val uris = ArrayList(files.map { uri(ctx, it) })
        val mime = files.map { Storage.mime(it) }.distinct().singleOrNull() ?: "*/*"
        return if (uris.size == 1) Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).setType(mime).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }

    /** امتدادات الكتب التي يقرؤها تطبيق «مقروءات». */
    val BOOK = setOf("pdf", "epub", "docx", "txt", "html", "htm", "md")
    const val MAQRUAT_URL = "https://aszs111.github.io/seer/"
    fun isBook(f: File) = f.extension.lowercase() in BOOK

    /**
     * يرسل الكتب إلى «مقروءات» (تطبيق ويب مثبّت على الشاشة الرئيسية) عبر قائمة المشاركة.
     * يبحث عن التطبيق باسمه بين من يستقبلون المشاركة؛ وإن لم يجده فتح موقعه ليُثبَّت.
     * يعيد false إن لم يكن «مقروءات» مثبّتًا.
     */
    fun toMaqruat(ctx: Context, files: List<File>): Boolean {
        val i = intent(ctx, files).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val uris = files.map { uri(ctx, it) }
        i.clipData = android.content.ClipData.newRawUri("", uris[0]).also { c -> uris.drop(1).forEach { c.addItem(android.content.ClipData.Item(it)) } }
        val target = ctx.packageManager.queryIntentActivities(i, 0).firstOrNull {
            it.loadLabel(ctx.packageManager).toString().contains("مقروءات") || it.activityInfo.packageName.startsWith("org.chromium.webapk") && it.activityInfo.applicationInfo.loadLabel(ctx.packageManager).toString().contains("مقروءات")
        }
        if (target != null) {
            i.setClassName(target.activityInfo.packageName, target.activityInfo.name)
            ctx.startActivity(i); return true
        }
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MAQRUAT_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return false
    }

    fun share(ctx: Context, files: List<File>) {
        val i = intent(ctx, files).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "مشاركة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Sends straight to the system Bluetooth sharing screen; falls back to the share sheet. */
    fun bluetooth(ctx: Context, files: List<File>) {
        val i = intent(ctx, files).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val bt = ctx.packageManager.queryIntentActivities(i, 0).firstOrNull { it.activityInfo.packageName.contains("bluetooth", true) }
        if (bt != null) {
            i.setClassName(bt.activityInfo.packageName, bt.activityInfo.name)
            try { ctx.startActivity(i); return } catch (_: ActivityNotFoundException) {}
        }
        share(ctx, files)
    }

    /** APKs go straight to the system installer; Durj must be allowed to install apps first. */
    fun installApk(ctx: Context, f: File) {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            android.widget.Toast.makeText(ctx, "اسمح لدُرج بتثبيت التطبيقات، ثم ارجع واضغط مرة أخرى", android.widget.Toast.LENGTH_LONG).show()
            ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, f), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (_: Exception) {}
    }

    /** Always asks which app (used by the viewer's «فتح بتطبيق آخر» button). */
    fun openWith(ctx: Context, f: File) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, f), Storage.mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { ctx.startActivity(Intent.createChooser(i, "فتح بـ").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    fun open(ctx: Context, f: File) {
        if (f.name.endsWith(".apk", true)) { installApk(ctx, f); return }
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, f), Storage.mime(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) }
        catch (_: android.content.ActivityNotFoundException) { android.widget.Toast.makeText(ctx, "لا يوجد تطبيق يفتح هذا النوع", android.widget.Toast.LENGTH_SHORT).show() }
        catch (_: Exception) {}
    }
}

object Net {
    fun addresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { n -> n.inetAddresses.toList().filterIsInstance<Inet4Address>().map { it.hostAddress ?: "" } }
            .filter { it.isNotBlank() }
    } catch (e: Exception) { emptyList() }
}

/**
 * Wi-Fi sharing: any phone, computer or TV on the same network (or connected to this
 * phone's hotspot) opens http://IP:PORT in a browser, enters the code, then browses,
 * downloads and uploads files.
 */
class WifiServer(private val ctx: Context, port: Int, val code: String) : NanoHTTPD(port) {
    private val roots = Storage.roots(ctx)

    private fun allowed(p: String) = roots.any { p == it.path || p.startsWith(it.path + "/") } && !p.contains("/../")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    override fun serve(session: IHTTPSession): Response {
        val cookie = session.cookies.read("durj")
        val qk = session.parameters["k"]?.firstOrNull()
        if (session.uri == "/font.ttf") return fontResponse()
        if (cookie != code && qk != code) return html(loginPage(qk != null))
        val r = when {
            session.method == Method.POST && session.uri == "/up" -> upload(session)
            session.uri == "/dl" -> download(session.parameters["p"]?.firstOrNull() ?: "")
            else -> html(listPage(session.parameters["p"]?.firstOrNull() ?: roots[0].path))
        }
        if (qk == code) r.addHeader("Set-Cookie", "durj=$code; Path=/; HttpOnly")
        return r
    }

    private fun fontResponse(): Response = try {
        newChunkedResponse(Response.Status.OK, "font/ttf", ctx.assets.open("markazi.ttf"))
    } catch (e: Exception) { newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "") }

    private fun html(body: String) = newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", page(body))

    private fun page(body: String) = """<!DOCTYPE html><html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>دُرج</title><style>
@font-face{font-family:M;src:url(/font.ttf)}body{font-family:M,serif;font-size:22px;margin:0;background:#f6f4ef;color:#1f2a2b}
header{background:#1f6f5c;color:#fff;padding:12px 18px;font-size:28px}main{padding:12px 18px;max-width:1000px;margin:auto}
a{color:#1f6f5c;text-decoration:none}.r{display:flex;justify-content:space-between;gap:10px;padding:10px 12px;background:#fff;border-bottom:1px solid #e3dfd6}
.r:focus-within,.r:hover{background:#e7f2ee}.m{color:#6b7475;direction:ltr;font-size:18px}.b{background:#1f6f5c;color:#fff;border:0;border-radius:10px;padding:6px 16px;font:inherit}
input{font:inherit}.up{background:#fff;padding:12px;border-radius:12px;margin:10px 0}</style></head><body><header>دُرج</header><main>$body</main></body></html>"""

    private fun loginPage(wrong: Boolean) = """<form method="get" style="text-align:center;margin-top:40px">
<p>${if (wrong) "الرمز غير صحيح، حاول مرة أخرى" else "أدخل الرمز الظاهر في تطبيق دُرج على الجوال"}</p>
<input name="k" inputmode="numeric" autofocus style="font-size:40px;width:180px;text-align:center;letter-spacing:8px"><br><br>
<button class="b">دخول</button></form>"""

    private fun listPage(path: String): String {
        val dir = File(if (allowed(path)) path else roots[0].path)
        val sb = StringBuilder()
        sb.append("<p>")
        roots.forEach { sb.append("<a href=\"/?p=${enc(it.path)}\">${it.label}</a> &nbsp; ") }
        sb.append("</p><p class=\"m\" style=\"text-align:right\">${esc(dir.absolutePath)}</p>")
        sb.append("""<form class="up" method="post" action="/up?p=${enc(dir.absolutePath)}" enctype="multipart/form-data">
رفع ملفات إلى هذا المجلد: <input type="file" name="file" multiple> <button class="b">رفع</button></form>""")
        if (roots.none { it.path == dir.absolutePath }) dir.parentFile?.let { sb.append("<div class=\"r\"><a href=\"/?p=${enc(it.absolutePath)}\">⬆ المجلد الأعلى</a></div>") }
        val kids = (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
        kids.forEach { f ->
            if (f.isDirectory) sb.append("<div class=\"r\"><a href=\"/?p=${enc(f.absolutePath)}\">📁 ${esc(f.name)}</a></div>")
            else sb.append("<div class=\"r\"><a href=\"/dl?p=${enc(f.absolutePath)}\">${esc(f.name)}</a><span class=\"m\">${com.aszs111.durj.data.Fmt.size(f.length())}</span></div>")
        }
        if (kids.isEmpty()) sb.append("<p class=\"m\">المجلد فارغ</p>")
        return sb.toString()
    }

    private fun download(path: String): Response {
        val f = File(path)
        if (!allowed(path) || !f.isFile) return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "not found")
        val r = newFixedLengthResponse(Response.Status.OK, Storage.mime(f), FileInputStream(f), f.length())
        r.addHeader("Content-Disposition", "attachment; filename*=UTF-8''" + enc(f.name).replace("+", "%20"))
        return r
    }

    private fun upload(s: IHTTPSession): Response {
        val files = HashMap<String, String>()
        s.parseBody(files)
        val dirPath = s.parameters["p"]?.firstOrNull() ?: roots[0].path
        val dir = File(if (allowed(dirPath)) dirPath else roots[0].path)
        val names = s.parameters["file"] ?: emptyList()
        var n = 0
        names.forEachIndexed { i, name ->
            val tmp = files[if (i == 0) "file" else "file${i + 1}"] ?: return@forEachIndexed
            val safe = File(name).name.ifBlank { "file" }
            if (Storage.move(File(tmp), Storage.uniqueTarget(dir, safe))) n++
        }
        Storage.rescan(ctx, listOf(dir.absolutePath))
        received += n
        return html("<p>تم رفع $n ملف ✔</p><p><a href=\"/?p=${enc(dir.absolutePath)}\">رجوع للمجلد</a></p>")
    }

    @Volatile var received = 0
}
