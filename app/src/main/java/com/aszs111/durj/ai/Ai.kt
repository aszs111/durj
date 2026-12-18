package com.aszs111.durj.ai

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import com.aszs111.durj.data.FileItem
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Settings for Gemini (user's own key). */
object AiPrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("ai", Context.MODE_PRIVATE)
    fun key(ctx: Context) = p(ctx).getString("key", "") ?: ""
    fun model(ctx: Context) = p(ctx).getString("model", "gemini-2.5-flash") ?: "gemini-2.5-flash"
    fun save(ctx: Context, key: String, model: String) = p(ctx).edit().putString("key", key.trim()).putString("model", model.trim()).apply()
}

/** On-device image labels (ML Kit, offline), cached in labels.json */
object ImageIndex {
    private var cache: MutableMap<String, String>? = null
    private fun file(ctx: Context) = File(ctx.filesDir, "labels.json")

    fun load(ctx: Context): MutableMap<String, String> {
        val cached = cache
        if (cached != null) return cached
        val m = mutableMapOf<String, String>()
        try { val o = JSONObject(file(ctx).readText()); o.keys().forEach { m[it] = o.getString(it) } } catch (_: Exception) {}
        cache = m; return m
    }

    fun save(ctx: Context) {
        val o = JSONObject(); load(ctx).forEach { (k, v) -> o.put(k, v) }
        file(ctx).writeText(o.toString())
    }

    fun indexed(ctx: Context) = load(ctx).size

    fun build(ctx: Context, files: List<FileItem>, progress: (Int, Int) -> Unit) {
        val m = load(ctx)
        val todo = files.filter { it.cat == "صور" && it.ext != "svg" && it.path !in m }
        val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build())
        todo.forEachIndexed { i, f ->
            try {
                val o = BitmapFactory.Options().apply { inSampleSize = 4 }
                val bmp = BitmapFactory.decodeFile(f.path, o)
                if (bmp != null) {
                    val labels = Tasks.await(labeler.process(InputImage.fromBitmap(bmp, 0)), 20, TimeUnit.SECONDS)
                    m[f.path] = labels.joinToString(",") { it.text.lowercase() }
                    bmp.recycle()
                } else m[f.path] = ""
            } catch (_: Throwable) { m[f.path] = "" }
            if (i % 25 == 0) { progress(i, todo.size); save(ctx) }
        }
        labeler.close(); save(ctx); progress(todo.size, todo.size)
    }

    /** Small Arabic → ML Kit label dictionary for searching without Gemini. */
    val arabic = mapOf(
        "سيارة" to "car", "سيارات" to "car", "طعام" to "food", "أكل" to "food", "بحر" to "sea", "شاطئ" to "beach",
        "سماء" to "sky", "شجرة" to "tree", "أشجار" to "tree", "نبات" to "plant", "زهرة" to "flower", "ورد" to "flower",
        "جبل" to "mountain", "صحراء" to "desert", "رمل" to "sand", "قطة" to "cat", "قط" to "cat", "كلب" to "dog",
        "طائر" to "bird", "طيور" to "bird", "جمل" to "camel", "حصان" to "horse", "شخص" to "person", "ناس" to "person",
        "أطفال" to "child", "طفل" to "child", "مسجد" to "mosque", "مبنى" to "building", "بيت" to "house", "مدينة" to "city",
        "ليل" to "night", "غروب" to "sunset", "ثلج" to "snow", "ماء" to "water", "نهر" to "river", "بحيرة" to "lake",
        "ورقة" to "paper", "وثيقة" to "paper", "مستند" to "paper", "كتاب" to "book", "شاشة" to "screenshot", "لقطة شاشة" to "screenshot",
        "حاسب" to "computer", "جوال" to "mobile phone", "طاولة" to "table", "كرسي" to "chair", "عرس" to "wedding", "زواج" to "wedding",
        "حفلة" to "party", "كعكة" to "cake", "قهوة" to "coffee", "تمر" to "fruit", "فاكهة" to "fruit", "طريق" to "road", "خيمة" to "tent",
    )
}

/** Structured search produced by Gemini from a natural-language request. */
data class AiQuery(
    val nameWords: List<String> = emptyList(),
    val labels: List<String> = emptyList(),
    val cats: List<String> = emptyList(),
    val exts: List<String> = emptyList(),
    val fromMs: Long? = null,
    val toMs: Long? = null,
    val minSize: Long? = null,
    val maxSize: Long? = null,
    val pathWords: List<String> = emptyList(),
    val explain: String = "",
)

object Gemini {
    fun call(ctx: Context, parts: JSONArray, json: Boolean): String {
        val key = AiPrefs.key(ctx)
        require(key.isNotBlank()) { "أدخل مفتاح Gemini في الإعدادات أولًا" }
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${AiPrefs.model(ctx)}:generateContent")
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        if (json) body.put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        val c = url.openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 20000; c.readTimeout = 90000
        c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("x-goog-api-key", key)
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().readText()
        if (code !in 200..299) throw RuntimeException("خطأ من Gemini ($code): " + txt.take(300))
        return JSONObject(txt).getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            .getJSONArray("parts").getJSONObject(0).getString("text")
    }

    fun parseQuery(ctx: Context, q: String, nowMs: Long): AiQuery {
        val prompt = """
أنت محوّل طلبات بحث في ملفات جوال. حوّل طلب المستخدم إلى JSON فقط بهذه الحقول (اترك ما لا يلزم فارغًا أو null):
{"nameWords":[كلمات قد تكون في اسم الملف بالعربية والإنجليزية],
 "labels":[وسوم إنجليزية لمحتوى الصورة من مفردات ML Kit مثل car, food, beach, person, paper, mosque, desert, flower, screenshot],
 "cats":[من: صور، فيديو، صوت، مستندات، أرشيف، تطبيقات، أكواد],
 "exts":[امتدادات بأحرف صغيرة], "fromMs":رقم أو null, "toMs":رقم أو null,
 "minSize":بايت أو null, "maxSize":بايت أو null, "pathWords":[كلمات في مسار المجلد مثل WhatsApp, Download, DCIM, Telegram],
 "explain":"جملة عربية قصيرة تشرح البحث"}
الوقت الحالي بالمللي ثانية: $nowMs. الطلب: «$q»""".trimIndent()
        val o = JSONObject(call(ctx, JSONArray().put(JSONObject().put("text", prompt)), true))
        fun arr(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList()
        fun num(k: String) = if (o.isNull(k) || !o.has(k)) null else o.optLong(k).takeIf { it > 0 }
        return AiQuery(arr("nameWords"), arr("labels").map { it.lowercase() }, arr("cats"), arr("exts").map { it.lowercase() },
            num("fromMs"), num("toMs"), num("minSize"), num("maxSize"), arr("pathWords"), o.optString("explain"))
    }

    fun askImage(ctx: Context, path: String, question: String): String {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 1600) s *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
            ?: throw RuntimeException("تعذر فتح الصورة")
        val bos = ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, bos); bmp.recycle()
        val parts = JSONArray()
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP))))
            .put(JSONObject().put("text", question))
        return call(ctx, parts, false)
    }
}

object AiSearch {
    fun apply(files: List<FileItem>, q: AiQuery, labels: Map<String, String>): List<FileItem> = files.filter { f ->
        val name = f.name.lowercase(); val path = f.path.lowercase()
        (q.cats.isEmpty() || f.cat in q.cats) &&
        (q.exts.isEmpty() || f.ext in q.exts) &&
        (q.fromMs == null || f.date >= q.fromMs) && (q.toMs == null || f.date <= q.toMs) &&
        (q.minSize == null || f.size >= q.minSize) && (q.maxSize == null || f.size <= q.maxSize) &&
        (q.pathWords.isEmpty() || q.pathWords.any { path.contains(it.lowercase()) }) &&
        (q.nameWords.isEmpty() && q.labels.isEmpty() ||
            q.nameWords.any { name.contains(it.lowercase()) } ||
            (labels[f.path]?.let { l -> q.labels.any { l.contains(it) } } ?: false))
    }

    /** Offline fallback: words matched against names and image labels via the Arabic dictionary. */
    fun offline(files: List<FileItem>, text: String, labels: Map<String, String>): List<FileItem> {
        val words = text.trim().split(Regex("\\s+")).filter { it.length > 1 }
        if (words.isEmpty()) return emptyList()
        val lbl = words.mapNotNull { w -> ImageIndex.arabic[w] ?: ImageIndex.arabic[w.removePrefix("ال")] ?: w.lowercase().takeIf { it.all { c -> c in 'a'..'z' } } }
        return files.filter { f ->
            val n = f.name.lowercase()
            words.any { n.contains(it.lowercase()) } || (labels[f.path]?.let { l -> lbl.any { l.contains(it) } } ?: false)
        }
    }
}
