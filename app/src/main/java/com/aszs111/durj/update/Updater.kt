package com.aszs111.durj.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import com.aszs111.durj.cloud.Http
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Checks the GitHub release and installs the new APK in place, reporting the real reason if it fails. */
object Updater {
    private const val API = "https://api.github.com/repos/aszs111/durj/releases/latest"
    private const val APK = "https://github.com/aszs111/durj/releases/latest/download/durj.apk"
    private const val ACTION = "com.aszs111.durj.INSTALL_STATUS"

    data class Info(val remote: Long, val name: String, val local: Long)

    fun localVersion(c: Context): Long {
        val p = c.packageManager.getPackageInfo(c.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
    }

    fun check(c: Context): Info {
        val o = JSONObject(Http.call("GET", API, mapOf("Accept" to "application/vnd.github+json")))
        val body = o.optString("body")
        val vc = Regex("vc=(\\d+)").find(body)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return Info(vc, o.optString("name"), localVersion(c))
    }

    fun download(c: Context, progress: (Int) -> Unit): File {
        val dest = File(c.cacheDir, "update/durj.apk").apply { parentFile?.mkdirs(); delete() }
        var url = APK; var conn: HttpURLConnection
        var hops = 0
        while (true) { // follow GitHub's redirect to its file storage
            conn = URL(url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false; conn.connectTimeout = 20000; conn.readTimeout = 60000
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 5) { url = conn.getHeaderField("Location"); conn.disconnect(); continue }
            if (code !in 200..299) throw RuntimeException("تعذر تنزيل التحديث (HTTP $code)")
            break
        }
        val total = conn.contentLengthLong
        conn.inputStream.use { i -> dest.outputStream().use { o ->
            val buf = ByteArray(1 shl 16); var got = 0L
            while (true) { val n = i.read(buf); if (n <= 0) break; o.write(buf, 0, n); got += n; if (total > 0) progress((got * 100 / total).toInt()) }
        } }
        return dest
    }

    /** Installs with PackageInstaller; [onStatus] gets a clear Arabic message (or null on success). */
    fun install(c: Context, apk: File, onStatus: (String?) -> Unit) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("durj.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, i: Intent) {
                    when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            @Suppress("DEPRECATION")
                            (i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            return
                        }
                        PackageInstaller.STATUS_SUCCESS -> onStatus(null)
                        else -> onStatus(reason(st, i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
                    }
                    runCatching { ctx.unregisterReceiver(this) }
                }
            }
            ContextCompat.registerReceiver(c, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val sender = PendingIntent.getBroadcast(c, id, Intent(ACTION).setPackage(c.packageName), flags)
            s.commit(sender.intentSender)
        }
    }

    private fun reason(st: Int, msg: String?): String = when (st) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> "أُلغي التثبيت."
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "منع النظام التثبيت (حماية الجهاز أو Play Protect)."
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "تعارض مع النسخة المثبّتة: توقيعها مختلف. احذف دُرج ثم ثبّته من جديد مرة واحدة."
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "النسخة لا تناسب هذا الجهاز."
        PackageInstaller.STATUS_FAILURE_INVALID -> "ملف التحديث تالف. أعد المحاولة."
        PackageInstaller.STATUS_FAILURE_STORAGE -> "لا توجد مساحة كافية."
        else -> "فشل التثبيت."
    } + (msg?.let { "\n$it" } ?: "")
}
