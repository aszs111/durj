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
    /** "auto" = pick the newest Flash model this key can use. */
    fun model(ctx: Context) = (p(ctx).getString("model", "auto") ?: "auto").let { if (it.isBlank() || it == "gemini-2.5-flash") "auto" else it }
    fun picked(ctx: Context) = p(ctx).getString("picked", "") ?: ""
    fun setPicked(ctx: Context, m: String) = p(ctx).edit().putString("picked", m).apply()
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
    /** "size_desc", "size_asc", "date_desc", "date_asc", "name", "type" or "" */
    val sort: String = "",
)

object Gemini {
    private fun get(ctx: Context, url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 30000
        c.setRequestProperty("x-goog-api-key", AiPrefs.key(ctx))
        val code = c.responseCode
        return code to ((if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: "")
    }

    /** Lists the models this key may use and returns generateContent-capable Flash models, newest first. */
    fun availableModels(ctx: Context): List<String> {
        val (code, txt) = get(ctx, "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000")
        if (code !in 200..299) throw RuntimeException(explain(code, txt))
        val a = JSONObject(txt).optJSONArray("models") ?: JSONArray()
        val names = (0 until a.length()).map { a.getJSONObject(it) }.filter { m ->
            val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
            methods.contains("generateContent")
        }.map { it.getString("name").removePrefix("models/") }
        val bad = listOf("tts", "image", "live", "embedding", "audio", "robotics", "computer", "thinking-exp", "learnlm", "gemma")
        fun ver(n: String) = Regex("gemini-(\\d+(?:\\.\\d+)?)").find(n)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        return names.filter { n -> n.startsWith("gemini-") && n.contains("flash") && bad.none { n.contains(it) } }
            .sortedWith(compareByDescending<String> { ver(it) }.thenBy { if (it.contains("lite")) 1 else 0 }.thenBy { if (it.contains("preview") || it.contains("exp")) 1 else 0 }.thenBy { it.length })
    }

    /** Turns Google's error into a clear Arabic message. */
    fun explain(code: Int, txt: String): String {
        val msg = try { JSONObject(txt).getJSONObject("error").optString("message") } catch (e: Exception) { txt.take(200) }
        val ar = when {
            code == 400 && msg.contains("API key", true) -> "المفتاح غير صحيح. انسخه من جديد كاملًا."
            code == 401 -> "رفضت Google المفتاح (401). تأكد أنك نسخته كاملًا، وأن Generative Language API مفعّلة في المشروع."
            code == 403 && msg.contains("not been used", true) -> "واجهة Generative Language API غير مفعّلة في مشروع المفتاح. فعّلها ثم انتظر دقائق."
            code == 403 -> "لا يملك المفتاح صلاحية هذا الطلب (403)."
            code == 404 -> "النموذج غير متاح لهذا المفتاح (404)."
            code == 429 && msg.contains("limit: 0", true) -> "هذا النموذج غير مسموح لمشروعك في المستوى المجاني."
            code == 429 -> "تجاوزت حد الطلبات مؤقتًا. انتظر دقيقة."
            code == 503 || code == 500 || code == 502 || code == 504 -> "خوادم Gemini مزدحمة الآن، والمشكلة مؤقتة من جهة Google."
            else -> "خطأ من Gemini ($code)."
        }
        return "$ar\n$msg".trim()
    }

    private fun post(ctx: Context, model: String, body: JSONObject): Pair<Int, String> {
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 20000; c.readTimeout = 90000
        c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("x-goog-api-key", AiPrefs.key(ctx))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        return code to ((if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: "")
    }

    fun call(ctx: Context, parts: JSONArray, json: Boolean): String {
        require(AiPrefs.key(ctx).isNotBlank()) { "أدخل مفتاح Gemini في: الأدوات ← الإعدادات" }
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        if (json) body.put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        val chosen = AiPrefs.model(ctx)
        val candidates = if (chosen != "auto") listOf(chosen) else {
            val picked = AiPrefs.picked(ctx)
            (listOf(picked).filter { it.isNotBlank() } + runCatching { availableModels(ctx) }.getOrElse { throw it }).distinct().take(6)
        }
        if (candidates.isEmpty()) throw RuntimeException("لم أجد نموذج Gemini متاحًا لهذا المفتاح.")
        var lastErr = ""
        for (m in candidates) {
            var (code, txt) = post(ctx, m, body)
            if (code in setOf(500, 502, 503, 504)) { Thread.sleep(1200); val r = post(ctx, m, body); code = r.first; txt = r.second }
            if (code in 200..299) {
                if (chosen == "auto") AiPrefs.setPicked(ctx, m)
                val cand = JSONObject(txt).optJSONArray("candidates")?.optJSONObject(0)
                val out = cand?.optJSONObject("content")?.optJSONArray("parts")?.let { p -> (0 until p.length()).joinToString("") { p.getJSONObject(it).optString("text") } }
                return out?.takeIf { it.isNotBlank() } ?: throw RuntimeException("لم يُرجع Gemini نصًا (قد يكون المحتوى محجوبًا).")
            }
            lastErr = explain(code, txt)
            // try the next model only when this one is unavailable to the key
            val tryNext = code == 404 || code in setOf(500, 502, 503, 504) || code == 403 && txt.contains("model", true) ||
                code == 429 && txt.contains("limit: 0") || code == 400 && txt.contains("model", true)
            if (!tryNext) break
            if (chosen == "auto" && m == AiPrefs.picked(ctx) && code !in setOf(500, 502, 503, 504)) AiPrefs.setPicked(ctx, "")
        }
        throw RuntimeException(lastErr)
    }

    /** Small request to check the key; returns the model that answered. */
    fun test(ctx: Context): String {
        call(ctx, JSONArray().put(JSONObject().put("text", "أجب بكلمة واحدة: تم")), false)
        return if (AiPrefs.model(ctx) == "auto") AiPrefs.picked(ctx) else AiPrefs.model(ctx)
    }

    fun parseQuery(ctx: Context, q: String, nowMs: Long): AiQuery {
        val prompt = """
أنت محوّل طلبات بحث في ملفات جوال. حوّل طلب المستخدم إلى JSON فقط بهذه الحقول (اترك ما لا يلزم فارغًا أو null):
{"nameWords":[كلمات قد تكون في اسم الملف بالعربية والإنجليزية],
 "labels":[وسوم إنجليزية لمحتوى الصورة من مفردات ML Kit مثل car, food, beach, person, paper, mosque, desert, flower, screenshot],
 "cats":[من: صور، فيديو، صوت، مستندات، أرشيف، تطبيقات، أكواد],
 "exts":[امتدادات بأحرف صغيرة], "fromMs":رقم أو null, "toMs":رقم أو null,
 "minSize":بايت أو null, "maxSize":بايت أو null, "pathWords":[كلمات في مسار المجلد مثل WhatsApp, Download, DCIM, Telegram],
 "sort":"إن طلب ترتيبًا: size_desc أو size_asc أو date_desc أو date_asc أو name أو type، وإلا فارغ",
 "explain":"جملة عربية قصيرة تشرح البحث"}
إن كان الطلب ترتيبًا فقط (مثل: رتب الملفات حسب الحجم) فاترك الشروط فارغة واملأ sort.
الوقت الحالي بالمللي ثانية: $nowMs. الطلب: «$q»""".trimIndent()
        val o = JSONObject(call(ctx, JSONArray().put(JSONObject().put("text", prompt)), true))
        fun arr(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList()
        fun num(k: String) = if (o.isNull(k) || !o.has(k)) null else o.optLong(k).takeIf { it > 0 }
        return AiQuery(arr("nameWords"), arr("labels").map { it.lowercase() }, arr("cats"), arr("exts").map { it.lowercase() },
            num("fromMs"), num("toMs"), num("minSize"), num("maxSize"), arr("pathWords"), o.optString("explain"), o.optString("sort"))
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
    fun sort(l: List<FileItem>, how: String): List<FileItem> = when (how) {
        "size_desc" -> l.sortedByDescending { it.size }
        "size_asc" -> l.sortedBy { it.size }
        "date_asc" -> l.sortedBy { it.date }
        "name" -> l.sortedBy { it.name.lowercase() }
        "type" -> l.sortedWith(compareBy<FileItem> { it.ext }.thenBy { it.name.lowercase() })
        else -> l.sortedByDescending { it.date }
    }

    fun apply(files: List<FileItem>, q: AiQuery, labels: Map<String, String>): List<FileItem> = files.filter { f ->
        val name = f.name.lowercase(); val path = f.path.lowercase()
        (q.cats.isEmpty() || f.cat in q.cats) &&
        (q.exts.isEmpty() || f.ext in q.exts) &&
        (q.fromMs == null || f.date >= q.fromMs) && (q.toMs == null || f.date <= q.toMs) &&
        (q.minSize == null || f.size >= q.minSize) && (q.maxSize == null || f.size <= q.maxSize) &&
        (q.pathWords.isEmpty() || q.pathWords.any { path.contains(it.lowercase()) }) &&
        (q.nameWords.isEmpty() && q.labels.isEmpty() ||
            q.nameWords.any { path.contains(it.lowercase()) } ||
            (labels[f.path]?.let { l -> q.labels.any { l.contains(it) } } ?: false))
    }

    /** Offline understanding of common Arabic requests: types, times, sources, size, then words. */
    fun parseOffline(text: String, now: Long = System.currentTimeMillis()): AiQuery {
        var t = " " + text.trim().replace(Regex("[،,.؟?]"), " ") + " "
        val cats = mutableListOf<String>(); val exts = mutableListOf<String>(); val paths = mutableListOf<String>()
        val explain = mutableListOf<String>()
        fun has(vararg w: String): Boolean { val hit = w.any { t.contains(" $it ") || t.contains(" ال$it ") }; if (hit) w.forEach { t = t.replace(" $it ", " ").replace(" ال$it ", " ") }; return hit }
        if (has("صور", "صورة", "الصور", "photos", "images")) { cats += "صور"; explain += "صور" }
        if (has("فيديو", "فيديوهات", "مقاطع", "مقطع", "videos")) { cats += "فيديو"; explain += "فيديو" }
        if (has("صوت", "صوتيات", "تسجيلات", "تسجيل", "اغاني", "محاضرات")) { cats += "صوت"; explain += "صوت" }
        if (has("pdf", "PDF", "بي دي اف")) { exts += "pdf"; explain += "PDF" }
        if (has("كتب", "كتاب")) { exts += listOf("pdf", "epub"); explain += "كتب" }
        if (has("مستندات", "مستند", "وثائق", "وورد")) { cats += "مستندات"; explain += "مستندات" }
        if (has("تطبيقات", "apk", "برامج")) { cats += "تطبيقات"; explain += "تطبيقات" }
        if (has("مضغوط", "مضغوطة", "zip", "أرشيف")) { cats += "أرشيف"; explain += "ملفات مضغوطة" }
        if (has("واتساب", "واتس", "whatsapp")) { paths += "whatsapp"; explain += "من واتساب" }
        if (has("تيليجرام", "تلغرام", "تليجرام", "telegram")) { paths += "telegram"; explain += "من تيليجرام" }
        if (has("التنزيلات", "تنزيلات", "المحملة", "download")) { paths += "download"; explain += "من التنزيلات" }
        if (has("الكاميرا", "كاميرا", "camera")) { paths += "dcim"; explain += "من الكاميرا" }
        if (has("لقطات", "سكرين", "screenshots")) { paths += "screenshot"; t = t.replace(" الشاشة ", " ").replace(" شاشة ", " "); explain += "لقطات الشاشة" }
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        fun startOfDay(c: java.util.Calendar) = c.apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
        var from: Long? = null; var to: Long? = null
        fun phrase(vararg p: String): Boolean { val hit = p.any { t.contains(it) }; if (hit) p.forEach { t = t.replace(it, " ") }; return hit }
        when {
            phrase("اليوم") -> { from = startOfDay(cal.clone() as java.util.Calendar).timeInMillis; explain += "اليوم" }
            phrase("أمس", "امس", "البارحة") -> { val c = startOfDay(cal.clone() as java.util.Calendar); to = c.timeInMillis; c.add(java.util.Calendar.DAY_OF_MONTH, -1); from = c.timeInMillis; explain += "أمس" }
            phrase("الأسبوع الماضي", "الاسبوع الماضي") -> { val c = startOfDay(cal.clone() as java.util.Calendar); c.add(java.util.Calendar.DAY_OF_MONTH, -7); to = c.timeInMillis; c.add(java.util.Calendar.DAY_OF_MONTH, -7); from = c.timeInMillis; explain += "الأسبوع الماضي" }
            phrase("هذا الأسبوع", "هذا الاسبوع", "الأسبوع", "الاسبوع") -> { val c = startOfDay(cal.clone() as java.util.Calendar); c.add(java.util.Calendar.DAY_OF_MONTH, -7); from = c.timeInMillis; explain += "آخر أسبوع" }
            phrase("الشهر الماضي") -> { val c = startOfDay(cal.clone() as java.util.Calendar); c.set(java.util.Calendar.DAY_OF_MONTH, 1); to = c.timeInMillis; c.add(java.util.Calendar.MONTH, -1); from = c.timeInMillis; explain += "الشهر الماضي" }
            phrase("هذا الشهر", "الشهر") -> { val c = startOfDay(cal.clone() as java.util.Calendar); c.set(java.util.Calendar.DAY_OF_MONTH, 1); from = c.timeInMillis; explain += "هذا الشهر" }
            phrase("السنة الماضية", "العام الماضي") -> { val c = startOfDay(cal.clone() as java.util.Calendar); c.set(java.util.Calendar.DAY_OF_YEAR, 1); to = c.timeInMillis; c.add(java.util.Calendar.YEAR, -1); from = c.timeInMillis; explain += "السنة الماضية" }
            phrase("هذه السنة", "هذا العام", "السنة") -> { val c = startOfDay(cal.clone() as java.util.Calendar); c.set(java.util.Calendar.DAY_OF_YEAR, 1); from = c.timeInMillis; explain += "هذه السنة" }
        }
        Regex("\\b(19|20)\\d{2}\\b").find(t)?.let { m ->
            val y = m.value.toInt(); val c = java.util.Calendar.getInstance().apply { clear(); set(y, 0, 1) }
            from = c.timeInMillis; c.add(java.util.Calendar.YEAR, 1); to = c.timeInMillis; t = t.replace(m.value, " "); explain += "سنة $y"
        }
        var sort = ""
        when {
            phrase("حسب الحجم", "بالحجم", "الأكبر", "الاكبر", "الأضخم") -> { sort = "size_desc"; explain += "الأكبر أولًا" }
            phrase("الأصغر", "الاصغر") -> { sort = "size_asc"; explain += "الأصغر أولًا" }
            phrase("الأقدم", "الاقدم") -> { sort = "date_asc"; explain += "الأقدم أولًا" }
            phrase("الأحدث", "الاحدث", "حسب التاريخ") -> { sort = "date_desc"; explain += "الأحدث أولًا" }
            phrase("حسب الاسم", "أبجدي", "ابجدي") -> { sort = "name"; explain += "حسب الاسم" }
            phrase("حسب النوع") -> { sort = "type"; explain += "حسب النوع" }
        }
        has("رتب", "ترتيب", "رتّب", "اعرض", "حسب")
        var minSize: Long? = null
        if (has("كبيرة", "الكبيرة", "كبير", "الكبير", "ضخمة")) { minSize = 50L shl 20; explain += "أكبر من 50 ميغا" }
        has("في", "من", "على", "عن", "التي", "الذي", "كل", "ملفات", "الملفات", "ملف", "جميع", "اعرض", "ابحث", "هات")
        val words = t.trim().split(Regex("\\s+")).filter { it.length > 1 }
        val labels = words.mapNotNull { w -> ImageIndex.arabic[w] ?: ImageIndex.arabic[w.removePrefix("ال")] ?: w.lowercase().takeIf { it.all { c -> c in 'a'..'z' } } }
        if (words.isNotEmpty()) explain += "«" + words.joinToString(" ") + "»"
        return AiQuery(words, labels, cats, exts, from, to, minSize, null, paths, explain.joinToString("، ").ifEmpty { "بحث" }, sort)
    }

    fun offline(files: List<FileItem>, text: String, labels: Map<String, String>): Pair<List<FileItem>, String> {
        val q = parseOffline(text)
        return apply(files, q, labels) to q.explain
    }
}
