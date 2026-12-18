package com.aszs111.durj.health

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.SystemClock
import android.os.storage.StorageManager
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aszs111.durj.MainActivity
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Fmt
import com.aszs111.durj.data.Storage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class Level { OK, TIP, WARN }

data class Advice(val level: Level, val title: String, val detail: String, val action: String? = null, val key: String = "")

data class JunkGroup(val title: String, val files: List<File>) { val size get() = files.sumOf { it.length() } }

data class AppCache(val pkg: String, val label: String, val cache: Long, val data: Long)

object Health {

    fun junk(files: List<FileItem>, ctx: Context): List<JunkGroup> {
        val apks = files.filter { it.ext == "apk" && it.path.contains("/Download", true) }.map { it.file }
        val thumbs = files.filter { it.path.contains("/.thumbnails/", true) }.map { it.file }
        val temps = files.filter { it.ext in setOf("tmp", "temp", "log", "crdownload", "part") || it.name.startsWith(".pending-") }.map { it.file }
        val empty = files.filter { it.size == 0L && !it.name.startsWith(".") }.map { it.file }
        val emptyDirs = mutableListOf<File>()
        fun walk(d: File, depth: Int) {
            if (depth > 30) return
            val kids = d.listFiles() ?: return
            if (kids.isEmpty() && depth > 0) { emptyDirs += d; return }
            kids.filter { it.isDirectory && !it.absolutePath.endsWith("/Android/data") && !it.absolutePath.endsWith("/Android/obb") && it.name != Storage.TRASH }
                .forEach { walk(it, depth + 1) }
        }
        Storage.roots(ctx).forEach { walk(File(it.path), 0) }
        return listOf(
            JunkGroup("ملفات تثبيت APK في التنزيلات", apks),
            JunkGroup("صور مصغّرة مخزنة (.thumbnails)", thumbs),
            JunkGroup("ملفات مؤقتة وسجلات وتنزيلات ناقصة", temps),
            JunkGroup("ملفات فارغة (حجمها صفر)", empty),
            JunkGroup("مجلدات فارغة", emptyDirs),
        ).filter { it.files.isNotEmpty() }
    }

    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val m = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return m == AppOpsManager.MODE_ALLOWED
    }

    /** Apps with the largest cache (needs Usage Access). */
    fun appCaches(ctx: Context): List<AppCache> {
        if (!hasUsageAccess(ctx)) return emptyList()
        val ssm = ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val pm = ctx.packageManager
        return pm.getInstalledApplications(0).mapNotNull { ai ->
            try {
                val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, ai.packageName, Process.myUserHandle())
                AppCache(ai.packageName, pm.getApplicationLabel(ai).toString(), s.cacheBytes, s.dataBytes)
            } catch (e: Exception) { null }
        }.filter { it.cache > 0 }.sortedByDescending { it.cache }.take(25)
    }

    fun advice(ctx: Context, junkBytes: Long, dupBytes: Long): List<Advice> {
        val out = mutableListOf<Advice>()
        val (free, total) = Storage.freeSpace(Environment.getExternalStorageDirectory().absolutePath)
        val pct = if (total > 0) free * 100 / total else 100
        out += when {
            pct < 10 -> Advice(Level.WARN, "الذاكرة شبه ممتلئة", "المتبقي ${Fmt.size(free)} فقط ($pct٪). امتلاء الذاكرة يبطئ الجوال ويوقف التحديثات. احذف الملفات المكررة والكبيرة.", "dups")
            pct < 20 -> Advice(Level.TIP, "المساحة الحرة قليلة", "المتبقي ${Fmt.size(free)} ($pct٪). يُستحسن إبقاء 20٪ فارغة على الأقل.", "dups")
            else -> Advice(Level.OK, "مساحة التخزين جيدة", "المتبقي ${Fmt.size(free)} من ${Fmt.size(total)}.")
        }
        if (junkBytes > 50L shl 20) out += Advice(Level.TIP, "ملفات غير لازمة", "يمكن توفير ${Fmt.size(junkBytes)} بحذف الملفات المؤقتة وملفات التثبيت القديمة.", "junk")
        if (dupBytes > 100L shl 20) out += Advice(Level.TIP, "ملفات مكررة", "المكررات تشغل ${Fmt.size(dupBytes)}.", "dups")

        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val ramPct = mi.availMem * 100 / mi.totalMem.coerceAtLeast(1)
        out += if (mi.lowMemory || ramPct < 15) Advice(Level.WARN, "الذاكرة العشوائية مضغوطة", "المتاح ${Fmt.size(mi.availMem)} فقط. أغلق التطبيقات الثقيلة أو أعد تشغيل الجوال.")
        else Advice(Level.OK, "الذاكرة العشوائية", "المتاح ${Fmt.size(mi.availMem)} من ${Fmt.size(mi.totalMem)}.")

        val days = SystemClock.elapsedRealtime() / 86_400_000L
        if (days >= 7) out += Advice(Level.TIP, "أعد تشغيل الجوال", "يعمل الجوال منذ $days أيام دون إعادة تشغيل. إعادة التشغيل تحرر الذاكرة وتنهي العمليات العالقة.")

        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (b != null) {
            val temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
            val health = b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)
            if (temp >= 42) out += Advice(Level.WARN, "البطارية ساخنة (${temp}°)", "الحرارة العالية تضر البطارية وتبطئ الجوال. أبعده عن الشمس وأوقف الشحن والألعاب مؤقتًا.")
            else if (temp > 0) out += Advice(Level.OK, "حرارة البطارية", "${temp}° — طبيعية.")
            if (health in setOf(BatteryManager.BATTERY_HEALTH_DEAD, BatteryManager.BATTERY_HEALTH_OVERHEAT, BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE, BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE))
                out += Advice(Level.WARN, "حالة البطارية سيئة", "يبلّغ النظام عن خلل في البطارية. يُنصح بفحصها في مركز صيانة.")
        }

        patchAgeDays()?.let { d ->
            if (d > 180) out += Advice(Level.WARN, "التحديث الأمني قديم", "آخر تحديث أمني منذ ${d / 30} شهرًا (${Build.VERSION.SECURITY_PATCH}). افتح الإعدادات ← تحديث النظام.", "update")
            else if (d > 90) out += Advice(Level.TIP, "تحقق من تحديثات النظام", "آخر تحديث أمني: ${Build.VERSION.SECURITY_PATCH}.", "update")
        }
        return out
    }

    fun patchAgeDays(): Long? = try {
        val t = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(Build.VERSION.SECURITY_PATCH)!!.time
        (System.currentTimeMillis() - t) / 86_400_000L
    } catch (e: Exception) { null }

    fun isUserApp(ai: ApplicationInfo) = ai.flags and ApplicationInfo.FLAG_SYSTEM == 0

    // ---------- notifications & daily check ----------
    const val CH = "durj_health"

    fun channel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "تنبيهات صحة الجوال", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun notify(ctx: Context, id: Int, title: String, text: String, tab: String) {
        channel(ctx)
        val pi = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi).setAutoCancel(true).build()
        try { ctx.getSystemService(NotificationManager::class.java).notify(id, n) } catch (_: SecurityException) {}
    }

    fun schedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("durj-health", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<HealthWorker>(24, TimeUnit.HOURS).build())
    }
}

class HealthWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val (free, total) = Storage.freeSpace(Environment.getExternalStorageDirectory().absolutePath)
        if (total > 0 && free * 100 / total < 10)
            Health.notify(ctx, 11, "الذاكرة شبه ممتلئة", "المتبقي ${Fmt.size(free)}. افتح دُرج لحذف المكررات والملفات غير اللازمة.", "health")
        // quick junk estimate: leftover APKs in Download + thumbnails
        val dl = File(Environment.getExternalStorageDirectory(), "Download")
        val apk = dl.listFiles()?.filter { it.name.endsWith(".apk", true) }?.sumOf { it.length() } ?: 0L
        val th = File(Environment.getExternalStorageDirectory(), "DCIM/.thumbnails").listFiles()?.sumOf { it.length() } ?: 0L
        if (apk + th > 300L shl 20)
            Health.notify(ctx, 12, "ملفات غير لازمة", "يمكن توفير ${Fmt.size(apk + th)} بحذف ملفات التثبيت القديمة والصور المصغّرة.", "health")
        Health.patchAgeDays()?.let { if (it > 180) Health.notify(ctx, 13, "التحديث الأمني قديم", "تحقق من تحديثات النظام لحماية جوالك.", "security") }
        return Result.success()
    }
}
