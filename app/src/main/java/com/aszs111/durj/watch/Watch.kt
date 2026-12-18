package com.aszs111.durj.watch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.io.File

object WatchPrefs {
    private fun p(c: Context) = c.getSharedPreferences("watch", Context.MODE_PRIVATE)
    fun enabled(c: Context) = p(c).getBoolean("on", true)
    fun photos(c: Context) = p(c).getBoolean("photos", false)
    fun set(c: Context, on: Boolean, photos: Boolean) = p(c).edit().putBoolean("on", on).putBoolean("photos", photos).apply()

    fun start(c: Context) {
        val i = Intent(c, WatchService::class.java)
        if (enabled(c)) c.startForegroundService(i) else c.stopService(i)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED && WatchPrefs.enabled(c)) WatchPrefs.start(c)
    }
}

/**
 * Watches download-type folders. When a new file finishes writing, opens NewFileActivity
 * as a separate floating window (needs "display over other apps"), otherwise posts a notification.
 */
class WatchService : Service() {
    private val observers = mutableListOf<FileObserver>()
    private val handler = Handler(Looper.getMainLooper())
    private val recent = HashMap<String, Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("watch", "مراقبة الملفات الجديدة", NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel("newfile", "ملف جديد", NotificationManager.IMPORTANCE_HIGH))
        val n = NotificationCompat.Builder(this, "watch").setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("دُرج يراقب التنزيلات الجديدة").setOngoing(true).setPriority(NotificationCompat.PRIORITY_MIN).build()
        ServiceCompat.startForeground(this, 7, n, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        restart()
        return START_STICKY
    }

    private fun folders(): List<File> {
        val r = Environment.getExternalStorageDirectory()
        val base = mutableListOf(
            File(r, "Download"), File(r, "Download/Bluetooth"), File(r, "Bluetooth"), File(r, "Documents"),
            File(r, "Download/Telegram"), File(r, "Telegram/Telegram Documents"), File(r, "Telegram/Telegram Video"),
            File(r, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"),
            File(r, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio"),
            File(r, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video"),
        )
        if (WatchPrefs.photos(this)) base += listOf(File(r, "DCIM/Camera"), File(r, "Pictures/Screenshots"), File(r, "DCIM/Screenshots"),
            File(r, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"), File(r, "Telegram/Telegram Images"))
        base += File(r, "Download").listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") } ?: emptyList()
        return base.filter { it.isDirectory }.distinctBy { it.absolutePath }
    }

    @Suppress("DEPRECATION")
    private fun restart() {
        observers.forEach { it.stopWatching() }; observers.clear()
        for (dir in folders()) {
            val o = object : FileObserver(dir.absolutePath, CLOSE_WRITE or MOVED_TO) {
                override fun onEvent(event: Int, path: String?) {
                    if (path == null) return
                    val f = File(dir, path)
                    handler.postDelayed({ check(f) }, 1500)
                }
            }
            o.startWatching(); observers += o
        }
    }

    private fun check(f: File) {
        val n = f.name.lowercase()
        if (n.startsWith(".") || n.endsWith(".crdownload") || n.endsWith(".part") || n.endsWith(".tmp") || n.endsWith(".download")) return
        if (!f.isFile || f.length() == 0L) return
        val now = System.currentTimeMillis()
        if ((recent[f.absolutePath] ?: 0) > now - 15_000) return
        recent[f.absolutePath] = now
        recent.entries.removeAll { it.value < now - 60_000 }
        val open = Intent(this, NewFileActivity::class.java).putExtra("path", f.absolutePath)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Settings.canDrawOverlays(this)) {
            try { startActivity(open); return } catch (_: Exception) {}
        }
        val pi = PendingIntent.getActivity(this, f.absolutePath.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = NotificationCompat.Builder(this, "newfile").setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("ملف جديد: ${f.name}").setContentText("اضغط لعرض الخيارات")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(pi).setAutoCancel(true).build()
        try { getSystemService(NotificationManager::class.java).notify(f.absolutePath.hashCode(), note) } catch (_: SecurityException) {}
    }

    override fun onDestroy() { observers.forEach { it.stopWatching() }; super.onDestroy() }
}
