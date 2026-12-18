package com.aszs111.durj.security

import android.Manifest
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.documentfile.provider.DocumentFile
import com.aszs111.durj.health.Health
import java.io.ByteArrayInputStream
import java.io.File
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

data class Finding(val sev: Int, val title: String, val where: String = "", val snippet: String = "", val pkg: String? = null)

data class AppRisk(val pkg: String, val label: String, val score: Int, val reasons: List<String>, val sideloaded: Boolean)

object DeviceScan {
    private val TRUSTED_STORES = setOf(
        "com.android.vending", "com.google.android.feedback", "com.sec.android.app.samsungapps",
        "com.huawei.appmarket", "com.xiaomi.market", "com.xiaomi.mipicks", "com.oppo.market", "com.heytap.market",
        "com.vivo.appstore", "com.amazon.venezia", "com.google.android.apps.work.clouddpc",
    )
    private val SPY_WORDS = listOf("spy", "stealth", "keylog", "monitor", "tracker", "spouse", "hidden", "snoop", "track")

    private fun knownStalkerware(ctx: Context): Set<String> = try {
        val out = mutableSetOf<String>()
        var inPkgs = false
        ctx.assets.open("stalkerware.yaml").bufferedReader().forEachLine { line ->
            val t = line.trim()
            if (t.endsWith(":") && !t.startsWith("-")) inPkgs = t == "packages:"
            else if (t.startsWith("packages:")) inPkgs = true
            else if (inPkgs && t.startsWith("- ")) out += t.removePrefix("- ").trim().trim('"', '\'')
        }
        out
    } catch (e: Exception) { emptySet() }

    private val DANGEROUS = mapOf(
        Manifest.permission.READ_SMS to "قراءة الرسائل", Manifest.permission.RECEIVE_SMS to "استقبال الرسائل",
        Manifest.permission.RECORD_AUDIO to "الميكروفون", Manifest.permission.CAMERA to "الكاميرا",
        Manifest.permission.ACCESS_FINE_LOCATION to "الموقع الدقيق", Manifest.permission.ACCESS_BACKGROUND_LOCATION to "الموقع في الخلفية",
        Manifest.permission.READ_CALL_LOG to "سجل المكالمات", Manifest.permission.READ_CONTACTS to "جهات الاتصال",
        Manifest.permission.PROCESS_OUTGOING_CALLS to "مراقبة المكالمات الصادرة",
    )

    fun apps(ctx: Context, progress: (Float) -> Unit): List<AppRisk> {
        val pm = ctx.packageManager
        val known = knownStalkerware(ctx)
        val acc = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        val notif = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: ""
        val admins = (ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager).activeAdmins?.map { it.packageName }?.toSet() ?: emptySet()
        @Suppress("DEPRECATION")
        val pkgs = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        return pkgs.mapIndexedNotNull { i, p ->
            if (i % 10 == 0) progress(i.toFloat() / pkgs.size)
            val ai = p.applicationInfo ?: return@mapIndexedNotNull null
            if (!Health.isUserApp(ai) || p.packageName == ctx.packageName) return@mapIndexedNotNull null
            val label = pm.getApplicationLabel(ai).toString()
            val reasons = mutableListOf<String>(); var score = 0
            if (p.packageName in known) { score += 100; reasons += "مدرج في قائمة برامج التجسس المعروفة (Stalkerware)" }
            val installer = try {
                if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(p.packageName).installingPackageName
                else @Suppress("DEPRECATION") pm.getInstallerPackageName(p.packageName)
            } catch (e: Exception) { null }
            val side = installer == null || installer !in TRUSTED_STORES
            if (side) { score += 10; reasons += "مثبّت من خارج المتجر" + (installer?.let { " ($it)" } ?: "") }
            if (pm.getLaunchIntentForPackage(p.packageName) == null) { score += 15; reasons += "لا يظهر له أيقونة في قائمة التطبيقات" }
            if (acc.contains(p.packageName + "/")) { score += 30; reasons += "مفعّل في «إمكانية الوصول» — يستطيع قراءة الشاشة والضغط نيابةً عنك" }
            if (notif.contains(p.packageName + "/")) { score += 20; reasons += "يقرأ كل الإشعارات والرسائل الواردة" }
            if (p.packageName in admins) { score += 25; reasons += "مسؤول جهاز (Device Admin) — يصعب حذفه" }
            val granted = grantedDangerous(p)
            if (granted.size >= 4) { score += 5 * granted.size; reasons += "صلاحيات حساسة كثيرة: " + granted.joinToString("، ") }
            val low = (p.packageName + " " + label).lowercase()
            if (SPY_WORDS.any { low.contains(it) }) { score += 15; reasons += "اسمه يوحي بالمراقبة" }
            if (score >= 20) AppRisk(p.packageName, label, score, reasons, side) else null
        }.sortedByDescending { it.score }
    }

    private fun grantedDangerous(p: PackageInfo): List<String> {
        val req = p.requestedPermissions ?: return emptyList()
        val flags = p.requestedPermissionsFlags ?: return emptyList()
        return req.indices.filter { flags[it] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }.mapNotNull { DANGEROUS[req[it]] }
    }

    fun system(ctx: Context): List<Finding> {
        val out = mutableListOf<Finding>()
        val cr = ctx.contentResolver
        if (Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1)
            out += Finding(3, "تصحيح USB مفعّل", "من يوصل جوالك بحاسب يمكنه تثبيت برامج وقراءة البيانات. أوقفه من خيارات المطوّر إن لم تحتجه.")
        if (Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1)
            out += Finding(1, "خيارات المطوّر مفعّلة", "لا خطر بذاتها، لكن أوقفها إن لم تكن تستعملها.")
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!km.isDeviceSecure) out += Finding(3, "لا يوجد قفل للشاشة", "أي شخص يمسك الجوال يصل لكل شيء. فعّل رمزًا أو بصمة.")
        Health.patchAgeDays()?.let { if (it > 180) out += Finding(2, "التحديث الأمني قديم", "آخر تحديث: ${Build.VERSION.SECURITY_PATCH}. الثغرات المعروفة بعده غير مسدودة.") }
        val su = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/app/Superuser.apk", "/data/adb/magisk")
        if (su.any { File(it).exists() } || Build.TAGS?.contains("test-keys") == true)
            out += Finding(2, "علامات روت (Root) على الجهاز", "الروت يعطّل كثيرًا من حمايات أندرويد. إن لم تفعله بنفسك فقد يكون الجهاز مخترقًا.")
        if (Build.VERSION.SDK_INT >= 26) {
            val pm = ctx.packageManager
            @Suppress("DEPRECATION")
            val canInstall = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).filter { p ->
                p.applicationInfo?.let { Health.isUserApp(it) } == true &&
                    p.requestedPermissions?.contains(Manifest.permission.REQUEST_INSTALL_PACKAGES) == true
            }.map { pm.getApplicationLabel(it.applicationInfo!!).toString() }
            if (canInstall.isNotEmpty()) out += Finding(1, "تطبيقات تطلب تثبيت تطبيقات أخرى", canInstall.take(12).joinToString("، ") + " — تأكد أنك سمحت لها عن قصد.")
        }
        if (out.isEmpty()) out += Finding(0, "لم يُعثر على ثغرات في إعدادات الجهاز", "")
        return out
    }

    fun openApp(ctx: Context, pkg: String) {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun uninstall(ctx: Context, pkg: String) {
        @Suppress("DEPRECATION")
        ctx.startActivity(Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Static analysis of an APK file or an installed app (e.g. your own apps). */
object ApkScan {
    @Suppress("DEPRECATION")
    private const val FLAGS = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or
        PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNATURES

    fun file(ctx: Context, path: String): List<Finding> {
        @Suppress("DEPRECATION")
        val p = ctx.packageManager.getPackageArchiveInfo(path, FLAGS) ?: return listOf(Finding(2, "تعذر تحليل الملف", "قد يكون الملف تالفًا أو ليس APK"))
        p.applicationInfo?.let { it.sourceDir = path; it.publicSourceDir = path }
        return analyze(ctx, p)
    }

    fun installed(ctx: Context, pkg: String): List<Finding> = try {
        @Suppress("DEPRECATION")
        analyze(ctx, ctx.packageManager.getPackageInfo(pkg, FLAGS))
    } catch (e: Exception) { listOf(Finding(2, "تعذر قراءة التطبيق", e.message ?: "")) }

    private fun analyze(ctx: Context, p: PackageInfo): List<Finding> {
        val out = mutableListOf<Finding>()
        val ai = p.applicationInfo
        val name = (ai?.let { ctx.packageManager.getApplicationLabel(it).toString() } ?: p.packageName) + " ${p.versionName ?: ""}"
        out += Finding(0, name, p.packageName)
        if (ai != null) {
            if (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) out += Finding(3, "التطبيق قابل للتصحيح (debuggable)", "يمكن لأي شخص يوصل الجوال بحاسب قراءة بيانات التطبيق. ابنِ نسخة release.")
            if (ai.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0) out += Finding(1, "allowBackup مفعّل", "بيانات التطبيق تُنسخ احتياطيًا ويمكن استخراجها. اجعله false إن كان فيها بيانات حساسة.")
            if (ai.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0) out += Finding(2, "يسمح باتصالات http غير المشفّرة", "اجعل usesCleartextTraffic=false أو استعمل network_security_config.")
            if (ai.targetSdkVersion < 30) out += Finding(2, "targetSdk قديم (${ai.targetSdkVersion})", "متجر Google Play يرفض الأهداف القديمة، وتفقد حمايات الإصدارات الحديثة.")
        }
        fun exported(kind: String, list: Array<out android.content.pm.ComponentInfo>?, perm: (android.content.pm.ComponentInfo) -> String?) {
            list?.filter { it.exported && perm(it) == null }?.forEach {
                if (it.name.endsWith("MainActivity") && kind == "Activity") return@forEach
                out += Finding(if (kind == "Provider") 3 else 2, "$kind مُصدَّر بلا صلاحية", it.name.substringAfterLast('.'), "تطبيقات أخرى تستطيع تشغيله. أضف android:exported=\"false\" أو صلاحية.")
            }
        }
        exported("Activity", p.activities) { (it as android.content.pm.ActivityInfo).permission }
        exported("Service", p.services) { (it as android.content.pm.ServiceInfo).permission }
        exported("Receiver", p.receivers) { (it as android.content.pm.ActivityInfo).permission }
        exported("Provider", p.providers) { (it as android.content.pm.ProviderInfo).readPermission }
        @Suppress("DEPRECATION")
        p.signatures?.firstOrNull()?.let { sig ->
            try {
                val c = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(sig.toByteArray())) as X509Certificate
                if (c.subjectX500Principal.name.contains("Android Debug")) out += Finding(2, "موقّع بشهادة التصحيح (debug)", "للنشر وقّعه بمفتاح release خاص بك واحفظ المفتاح جيدًا.")
            } catch (_: Exception) {}
        }
        val perms = p.requestedPermissions?.toList() ?: emptyList()
        val heavy = perms.filter { it.endsWith("READ_SMS") || it.endsWith("READ_CALL_LOG") || it.endsWith("SYSTEM_ALERT_WINDOW") || it.endsWith("MANAGE_EXTERNAL_STORAGE") || it.endsWith("QUERY_ALL_PACKAGES") }
        if (heavy.isNotEmpty()) out += Finding(1, "صلاحيات يدقق فيها متجر Google Play", heavy.joinToString("، ") { it.substringAfterLast('.') })
        if (out.size == 1) out += Finding(0, "لم يُعثر على مشكلات في الإعدادات", "")
        return out
    }
}

/** Rule-based scan of source code folders (picked with the system folder picker). */
object CodeScan {
    data class Rule(val sev: Int, val title: String, val re: Regex, val exts: Set<String>? = null, val count: Boolean = false)

    private val CODE = setOf("kt", "kts", "java", "js", "mjs", "ts", "jsx", "tsx", "html", "htm", "py", "xml", "gradle", "json", "properties", "swift", "dart", "php", "yml", "yaml", "sh", "env")
    private val SKIP_DIRS = setOf("node_modules", "build", ".gradle", ".git", "dist", ".idea")
    private val JS = setOf("js", "mjs", "ts", "jsx", "tsx", "html", "htm")

    val rules = listOf(
        Rule(3, "مفتاح Google API مكشوف في الكود", Regex("AIza[0-9A-Za-z\\-_]{35}")),
        Rule(3, "مفتاح OpenAI / Anthropic مكشوف", Regex("\\bsk-(ant-)?[A-Za-z0-9_\\-]{20,}")),
        Rule(3, "رمز GitHub مكشوف", Regex("\\b(ghp|gho|ghs|github_pat)_[A-Za-z0-9_]{20,}")),
        Rule(3, "مفتاح AWS مكشوف", Regex("\\bAKIA[0-9A-Z]{16}\\b")),
        Rule(3, "رمز Dropbox مكشوف", Regex("\\bsl\\.[A-Za-z0-9_\\-]{60,}")),
        Rule(3, "مفتاح خاص (Private Key) داخل ملف", Regex("-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----")),
        Rule(2, "كلمة مرور أو سرّ مكتوب صراحةً", Regex("(?i)(password|passwd|secret|api_?key|token)\\s*[:=]\\s*[\"'][^\"'\\s]{6,}[\"']")),
        Rule(2, "اتصال غير مشفّر (http://)", Regex("[\"']http://(?!localhost|127\\.0\\.0\\.1|10\\.|192\\.168\\.|schemas\\.android|www\\.w3\\.org|xmlpull)[^\"']+[\"']")),
        Rule(3, "قبول كل شهادات SSL", Regex("checkServerTrusted\\s*\\([^)]*\\)\\s*\\{\\s*\\}|ALLOW_ALL_HOSTNAME_VERIFIER|HostnameVerifier\\s*\\{[^}]*return\\s+true")),
        Rule(3, "تجاهل أخطاء SSL في WebView", Regex("\\.proceed\\(\\)")),
        Rule(2, "usesCleartextTraffic مفعّل", Regex("usesCleartextTraffic\\s*=\\s*\"true\""), setOf("xml")),
        Rule(3, "debuggable مفعّل في Manifest", Regex("android:debuggable\\s*=\\s*\"true\""), setOf("xml")),
        Rule(1, "allowBackup مفعّل", Regex("android:allowBackup\\s*=\\s*\"true\""), setOf("xml")),
        Rule(3, "addJavascriptInterface — خطر تنفيذ أوامر من صفحات الويب", Regex("addJavascriptInterface\\s*\\(")),
        Rule(2, "إتاحة الوصول للملفات من WebView", Regex("setAllowFileAccessFromFileURLs\\s*\\(\\s*true|setAllowUniversalAccessFromFileURLs\\s*\\(\\s*true|allowUniversalAccessFromFileURLs\\s*=\\s*true")),
        Rule(2, "eval() — تنفيذ نص كأنه كود", Regex("\\beval\\s*\\("), JS + setOf("py", "php")),
        Rule(2, "innerHTML بقيمة متغيّرة (خطر XSS)", Regex("\\.innerHTML\\s*\\+?=\\s*[^;]*(\\$\\{|\\+\\s*[a-zA-Z_])"), JS),
        Rule(2, "MODE_WORLD_READABLE/WRITEABLE", Regex("MODE_WORLD_(READABLE|WRITEABLE)")),
        Rule(2, "استعلام SQL مبني بدمج نصوص (خطر حقن SQL)", Regex("(rawQuery|execSQL)\\s*\\(\\s*\"[^\"]*\"\\s*\\+")),
        Rule(1, "تخزين بيانات حساسة بلا تشفير", Regex("(?i)putString\\s*\\(\\s*\"[^\"]*(password|token|secret|pin)[^\"]*\"")),
        Rule(1, "طباعة بيانات حساسة في السجل", Regex("(?i)Log\\.[dviwe]\\s*\\([^)]*(password|token|secret|apikey)")),
        Rule(2, "مسار تخزين ثابت /sdcard", Regex("[\"']/sdcard/")),
        Rule(2, "catch فارغ يخفي الأخطاء", Regex("catch\\s*\\([^)]*\\)\\s*\\{\\s*\\}")),
        Rule(1, "GlobalScope — كوروتين لا يُلغى", Regex("GlobalScope\\.(launch|async)"), setOf("kt")),
        Rule(1, "runBlocking — قد يجمّد الواجهة", Regex("\\brunBlocking\\s*[{(]"), setOf("kt")),
        Rule(1, "Thread.sleep — قد يجمّد الواجهة", Regex("Thread\\.sleep\\s*\\(")),
        Rule(1, "استعمال !! — انهيار إن كانت القيمة null", Regex("[A-Za-z0-9_)\\]]!!(?!=)"), setOf("kt"), true),
        Rule(1, "printStackTrace بدل معالجة الخطأ", Regex("\\.printStackTrace\\(\\)")),
        Rule(1, "ملاحظات TODO/FIXME لم تُنجز", Regex("\\b(TODO|FIXME|HACK|XXX)\\b"), null, true),
        Rule(1, "console.log متروك في الكود", Regex("console\\.log\\s*\\("), JS, true),
        Rule(1, "minSdk قديم جدًا (أقل من 21)", Regex("minSdk(Version)?\\s*[=:]?\\s*(1[0-9]|[0-9])\\b"), setOf("gradle", "kts")),
    )

    fun mask(s: String) = s.trim().take(220).replace(Regex("(AIza|sk-|ghp_|AKIA|sl\\.)[A-Za-z0-9_\\-]{6}[A-Za-z0-9_\\-]+")) { it.groupValues[1] + "••••••" }

    fun scanText(name: String, path: String, text: String, out: MutableList<Finding>) {
        val ext = if (name.startsWith(".env")) "env" else name.substringAfterLast('.', "").lowercase()
        val lines = text.lines()
        for (r in rules) {
            if (r.exts != null && ext !in r.exts) continue
            val hits = ArrayList<Int>()
            lines.forEachIndexed { i, l -> if (hits.size < 200 && r.re.containsMatchIn(l)) hits += i }
            if (hits.isEmpty()) continue
            if (r.count) out += Finding(r.sev, "${r.title} (${hits.size} مرة)", "$path:${hits[0] + 1}", mask(lines[hits[0]]))
            else hits.take(5).forEach { out += Finding(r.sev, r.title, "$path:${it + 1}", mask(lines[it])) }
        }
    }

    fun scanTree(ctx: Context, tree: Uri, progress: (Int) -> Unit): Pair<Int, List<Finding>> {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return 0 to emptyList()
        val out = mutableListOf<Finding>(); var n = 0
        fun walk(d: DocumentFile, prefix: String) {
            for (f in d.listFiles()) {
                val nm = f.name ?: continue
                if (f.isDirectory) { if (nm !in SKIP_DIRS) walk(f, "$prefix$nm/"); continue }
                val ext = nm.substringAfterLast('.', "").lowercase()
                if ((ext !in CODE && !nm.startsWith(".env")) || f.length() > 2_000_000) continue
                val text = try { ctx.contentResolver.openInputStream(f.uri)?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null } ?: continue
                scanText(nm, prefix + nm, text, out); n++
                if (n % 20 == 0) progress(n)
            }
        }
        walk(root, (root.name ?: "") + "/")
        return n to out.sortedByDescending { it.sev }
    }
}
