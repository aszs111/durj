package com.aszs111.durj.media

import android.content.Context
import android.graphics.BitmapFactory
import android.location.Geocoder
import android.media.MediaMetadataRetriever
import androidx.exifinterface.media.ExifInterface
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Storage
import com.aszs111.durj.health.Health
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

data class MediaInfo(
    var taken: Long = 0, var lat: Double? = null, var lon: Double? = null,
    var place: String = "", var faces: Int = -1, val tags: MutableSet<String> = mutableSetOf(),
)

enum class RuleType(val label: String) { PERSON("شخص"), PLACE("مكان"), DATE("تاريخ محدد"), THIS_WEEK("في مثل هذا الأسبوع") }

data class MemoryRule(val id: Long, val type: RuleType, val value: String)

/** Index of photos & videos: date taken, GPS place, faces, person tags. Saved in media.json */
object Gallery {
    private var idx: MutableMap<String, MediaInfo>? = null
    private fun file(c: Context) = File(c.filesDir, "media.json")
    val VIDEO = setOf("mp4", "mkv", "mov", "3gp", "m4v", "webm")

    fun load(c: Context): MutableMap<String, MediaInfo> {
        val cached = idx
        if (cached != null) return cached
        val m = mutableMapOf<String, MediaInfo>()
        try {
            val o = JSONObject(file(c).readText())
            o.keys().forEach { k ->
                val j = o.getJSONObject(k)
                val tags = j.optJSONArray("g")?.let { a -> MutableList(a.length()) { a.getString(it) }.toMutableSet() } ?: mutableSetOf()
                m[k] = MediaInfo(j.optLong("t"), if (j.has("a")) j.getDouble("a") else null, if (j.has("o")) j.getDouble("o") else null,
                    j.optString("p"), j.optInt("f", -1), tags)
            }
        } catch (_: Exception) {}
        idx = m; return m
    }

    @Synchronized fun save(c: Context) {
        val o = JSONObject()
        load(c).forEach { (k, v) ->
            val j = JSONObject().put("t", v.taken).put("p", v.place).put("f", v.faces)
            v.lat?.let { j.put("a", it) }; v.lon?.let { j.put("o", it) }
            if (v.tags.isNotEmpty()) j.put("g", JSONArray(v.tags.toList()))
            o.put(k, j)
        }
        file(c).writeText(o.toString())
    }

    fun isMedia(f: FileItem) = (f.cat == "صور" && f.ext != "svg" && f.ext != "gif") || f.ext in VIDEO

    private val exifDate = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)

    /** Reads dates, GPS, faces and place names for media not yet indexed. */
    fun build(c: Context, files: List<FileItem>, progress: (Int, Int) -> Unit) {
        val m = load(c)
        val todo = files.filter { isMedia(it) && it.path !in m && !it.path.contains("/.") }
        val faces = FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build())
        val geo = if (Geocoder.isPresent()) Geocoder(c, Locale("ar")) else null
        val placeCache = HashMap<String, String>()
        todo.forEachIndexed { i, f ->
            val info = MediaInfo(taken = f.date)
            try {
                if (f.ext in VIDEO) {
                    val r = MediaMetadataRetriever(); r.setDataSource(f.path)
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let { s ->
                        Regex("([+-]\\d+\\.\\d+)([+-]\\d+\\.\\d+)").find(s)?.let { info.lat = it.groupValues[1].toDouble(); info.lon = it.groupValues[2].toDouble() }
                    }
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let { d ->
                        try { SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US).parse(d.take(15))?.time?.takeIf { it > 0 }?.let { info.taken = it } } catch (_: Exception) {}
                    }
                    r.release()
                } else {
                    val e = ExifInterface(f.path)
                    e.latLong?.let { info.lat = it[0]; info.lon = it[1] }
                    (e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: e.getAttribute(ExifInterface.TAG_DATETIME))?.let { d ->
                        try { exifDate.parse(d)?.time?.let { info.taken = it } } catch (_: Exception) {}
                    }
                    val o = BitmapFactory.Options().apply { inSampleSize = 8 }
                    BitmapFactory.decodeFile(f.path, o)?.let { bmp ->
                        info.faces = try { Tasks.await(faces.process(InputImage.fromBitmap(bmp, 0)), 15, TimeUnit.SECONDS).size } catch (_: Exception) { -1 }
                        bmp.recycle()
                    }
                }
                val la = info.lat; val lo = info.lon
                if (la != null && lo != null && !(la == 0.0 && lo == 0.0)) {
                    val key = "%.2f,%.2f".format(Locale.US, la, lo)
                    info.place = placeCache.getOrPut(key) {
                        (try {
                            @Suppress("DEPRECATION")
                            geo?.getFromLocation(la, lo, 1)?.firstOrNull()?.let { a -> a.locality ?: a.subAdminArea ?: a.adminArea ?: a.countryName } ?: ""
                        } catch (_: Exception) { "" }).ifEmpty { key }
                    }
                }
            } catch (_: Throwable) {}
            m[f.path] = info
            if (i % 30 == 0) { progress(i, todo.size); save(c) }
        }
        faces.close(); save(c); progress(todo.size, todo.size)
    }

    fun tag(c: Context, paths: Collection<String>, name: String, add: Boolean) {
        val m = load(c)
        paths.forEach { p -> m.getOrPut(p) { MediaInfo(taken = File(p).lastModified()) }.tags.apply { if (add) add(name) else remove(name) } }
        save(c)
    }

    fun people(c: Context) = load(c).values.flatMap { it.tags }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }
    fun places(c: Context) = load(c).values.map { it.place }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().toList().sortedByDescending { it.second }

    // ---------- rules & weekly memories ----------
    private fun rp(c: Context) = c.getSharedPreferences("memories", Context.MODE_PRIVATE)

    fun rules(c: Context): List<MemoryRule> = try {
        val a = JSONArray(rp(c).getString("rules", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { MemoryRule(it.getLong("id"), RuleType.valueOf(it.getString("t")), it.getString("v")) } }
    } catch (_: Exception) { emptyList() }

    fun saveRules(c: Context, list: List<MemoryRule>) {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("id", it.id).put("t", it.type.name).put("v", it.value)) }
        rp(c).edit().putString("rules", a.toString()).apply()
    }

    /** DATE value: "MM-dd" (every year) or "yyyy-MM-dd". */
    fun matches(c: Context, rule: MemoryRule, now: Long = System.currentTimeMillis()): List<String> {
        val m = load(c)
        val cal = Calendar.getInstance()
        fun mmdd(t: Long): String { cal.timeInMillis = t; return "%02d-%02d".format(Locale.US, cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)) }
        fun week(t: Long): Pair<Int, Int> { cal.timeInMillis = t; return cal.get(Calendar.YEAR) to cal.get(Calendar.WEEK_OF_YEAR) }
        val (ny, nw) = week(now)
        return m.filter { (p, v) ->
            File(p).exists() && when (rule.type) {
                RuleType.PERSON -> rule.value in v.tags
                RuleType.PLACE -> v.place.contains(rule.value.trim(), true)
                RuleType.DATE -> { val d = rule.value.trim(); if (d.length == 5) mmdd(v.taken) == d else { cal.timeInMillis = v.taken; "%04d-%s".format(Locale.US, cal.get(Calendar.YEAR), mmdd(v.taken)) == d } }
                RuleType.THIS_WEEK -> week(v.taken).let { (y, w) -> w == nw && y < ny }
            }
        }.entries.sortedBy { it.value.taken }.map { it.key }
    }

    fun rulesEnsureDefault(c: Context) {
        if (!rp(c).contains("rules")) saveRules(c, listOf(MemoryRule(1, RuleType.THIS_WEEK, "")))
    }

    fun schedule(c: Context) {
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("durj-memories", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MemoriesWorker>(7, TimeUnit.DAYS).build())
    }

    fun ruleTitle(r: MemoryRule) = when (r.type) {
        RuleType.THIS_WEEK -> "في مثل هذا الأسبوع من السنوات الماضية"
        RuleType.PERSON -> "صور ${r.value}"
        RuleType.PLACE -> "ذكريات ${r.value}"
        RuleType.DATE -> "ذكرى ${r.value}"
    }
}

class MemoriesWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        // index any new media quickly (photos/videos in DCIM & Pictures only)
        val roots = Storage.roots(c).flatMap { listOf(File(it.path, "DCIM"), File(it.path, "Pictures")) }
        val files = mutableListOf<FileItem>(); var id = 0L
        roots.forEach { r -> r.walkTopDown().maxDepth(4).filter { it.isFile }.forEach { files += Storage.item(it, id++) } }
        Gallery.build(c, files) { _, _ -> }
        val rules = Gallery.rules(c)
        if (rules.isEmpty()) return Result.success()
        // pick the rule with matches, rotating each week
        val week = (System.currentTimeMillis() / (7 * 86_400_000L)).toInt()
        val withHits = rules.map { it to Gallery.matches(c, it) }.filter { it.second.isNotEmpty() }
        if (withHits.isEmpty()) return Result.success()
        val (rule, hits) = withHits[week % withHits.size]
        c.getSharedPreferences("memories", Context.MODE_PRIVATE).edit().putLong("last", rule.id).apply()
        Health.notify(c, 21, "ذكريات الأسبوع: ${Gallery.ruleTitle(rule)}", "${hits.size} صورة وفيديو بانتظارك في دُرج", "memories:${rule.id}")
        return Result.success()
    }
}
