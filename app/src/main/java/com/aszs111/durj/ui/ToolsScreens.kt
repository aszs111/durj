package com.aszs111.durj.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aszs111.durj.MainViewModel
import kotlinx.coroutines.launch
import com.aszs111.durj.ai.AiPrefs
import com.aszs111.durj.data.Fmt
import com.aszs111.durj.health.Health
import com.aszs111.durj.health.Level
import com.aszs111.durj.security.DeviceScan
import com.aszs111.durj.security.Finding
import com.aszs111.durj.watch.WatchPrefs

@Composable
fun TransferScreen(vm: MainViewModel) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            SectionTitle("النقل بالواي فاي — للحاسب والتلفزيون والجوالات")
            Text("شغّل المشاركة، ثم افتح العنوان الظاهر في متصفح أي جهاز متصل بالشبكة نفسها (أو بنقطة الاتصال من جوالك). تستطيع منه تصفح ملفات الجوال وتنزيلها، ورفع ملفات إلى الجوال.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            Button({ vm.toggleServer() }, Modifier.fillMaxWidth()) { Text(if (vm.serverOn) "إيقاف المشاركة" else "تشغيل المشاركة بالواي فاي") }
            if (vm.serverOn) {
                Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("افتح في المتصفح:", style = MaterialTheme.typography.bodyMedium)
                        if (vm.urls.isEmpty()) Text("لا يوجد اتصال شبكة. اتصل بالواي فاي أو شغّل نقطة الاتصال.", color = Warn)
                        vm.urls.forEach { SelectionContainer { Text(it, fontSize = 26.sp, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Ltr)) } }
                        Spacer(Modifier.height(8.dp))
                        Text("الرمز", style = MaterialTheme.typography.bodyMedium)
                        Text(vm.serverCode, fontSize = 44.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Monospace)
                        Text("لا تشارك الرمز إلا مع من تثق به؛ يتيح الوصول إلى ملفاتك ما دامت المشاركة شغّالة.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                }
            }
            SectionTitle("النقل بالبلوتوث")
            Text("حدد الملفات في قسم «الملفات» أو «المكررات» أو «الصور» (اضغط مطولًا ثم مرّر إصبعك)، ثم اضغط «بلوتوث» فتفتح شاشة اختيار الجهاز مباشرة. الملفات المستلمة بالبلوتوث تُحفظ في مجلد التنزيلات/Bluetooth، ويعرض لك دُرج نافذة بخياراتها فور وصولها.",
                style = MaterialTheme.typography.bodyMedium)
            SectionTitle("من جوال إلى جوال")
            Text("على الجوال الآخر: افتح العنوان أعلاه في متصفحه ثم نزّل ما تريد، أو ارفع إليه. إن لم توجد شبكة: شغّل نقطة الاتصال في أحد الجوالين واتصل بها من الآخر.",
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
fun ToolsScreen(vm: MainViewModel, start: String? = null) {
    var page by remember { mutableStateOf(start) }
    when (page) {
        "health" -> Sub("صحة الجوال", { page = null }) { HealthPage(vm) }
        "security" -> Sub("الأمان وكشف التجسس", { page = null }) { SecurityPage(vm) }
        "code" -> Sub("فحص الأكواد والتطبيقات", { page = null }) { CodePage(vm) }
        "trash" -> Sub("استرجاع المحذوفات", { page = null }) { RecoverPage(vm) }
        "settings" -> Sub("الإعدادات", { page = null }) { SettingsPage(vm) }
        else -> LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { ToolCard(Icons.Default.HealthAndSafety, "صحة الجوال", "الملفات غير اللازمة، الذاكرة المؤقتة، وإجراءات لتسريع الجوال") { page = "health" } }
            item { ToolCard(Icons.Default.Security, "الأمان وكشف التجسس", "تطبيقات مشبوهة، صلاحيات خطرة، وثغرات في الإعدادات") { page = "security" } }
            item { ToolCard(Icons.Default.BugReport, "فحص الأكواد والتطبيقات", "ابحث عن الأخطاء والثغرات في كود مشاريعك وملفات APK") { page = "code" } }
            item { ToolCard(Icons.Default.DeleteSweep, "استرجاع المحذوفات", "سلة دُرج، سلة النظام، سلال المعرض المخفية، Dropbox وGoogle Drive") { page = "trash" } }
            item { ToolCard(Icons.Default.Settings, "الإعدادات", "نوافذ الملفات الجديدة، مفتاح Gemini، التنبيهات") { page = "settings" } }
        }
    }
}

@Composable
private fun ToolCard(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 14.dp)) {
                Text(title, fontWeight = FontWeight.Bold)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Sub(title: String, back: () -> Unit, content: @Composable () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = back)
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        content()
    }
}

@Composable
private fun HealthPage(vm: MainViewModel) {
    val ctx = LocalContext.current
    LaunchedEffect(vm.files) { if (vm.files.isNotEmpty()) vm.checkHealth() }
    val chosen = remember { mutableStateOf(setOf<String>()) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        if (vm.healthBusy) item { Progress("جارٍ الفحص…", null) }
        item { SectionTitle("التنبيهات والاقتراحات") }
        items(vm.advice) { a ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SevTag(when (a.level) { Level.WARN -> 3; Level.TIP -> 1; else -> 0 })
                        Text("  " + a.title, fontWeight = FontWeight.Bold)
                    }
                    Text(a.detail, style = MaterialTheme.typography.bodyMedium)
                    if (a.action == "update") TextButton({ ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("فتح الإعدادات") }
                }
            }
        }
        item { SectionTitle("ملفات غير لازمة") }
        if (vm.junk.isEmpty() && !vm.healthBusy) item { Text("لا توجد ملفات غير لازمة 👌") }
        items(vm.junk) { g ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(g.title in chosen.value, { chosen.value = if (it) chosen.value + g.title else chosen.value - g.title })
                Column(Modifier.weight(1f)) { Text(g.title); Text("${g.files.size} عنصر — ${Fmt.size(g.size)}", style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (vm.junk.isNotEmpty()) item {
            Button({ vm.cleanJunk(vm.junk.filter { it.title in chosen.value }); chosen.value = emptySet() }, enabled = chosen.value.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()) { Text("تنظيف المحدد") }
        }
        item {
            SectionTitle("الذاكرة المؤقتة للتطبيقات")
            Text("أندرويد لا يسمح لأي تطبيق بمسح ذاكرة تطبيقات أخرى. اضغط على التطبيق لتفتح صفحة تخزينه ثم «مسح ذاكرة التخزين المؤقت».", style = MaterialTheme.typography.bodySmall)
            if (!Health.hasUsageAccess(ctx)) OutlinedButton({ ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                Text("اسمح لدُرج بقراءة أحجام التطبيقات")
            }
        }
        items(vm.caches) { c ->
            Row(Modifier.fillMaxWidth().clickable { DeviceScan.openApp(ctx, c.pkg) }.padding(vertical = 8.dp)) {
                Text(c.label, Modifier.weight(1f)); Text(Fmt.size(c.cache), color = if (c.cache > 500L shl 20) Warn else MaterialTheme.colorScheme.onSurface)
            }
            HorizontalDivider()
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
fun FindingCard(f: Finding, extra: (@Composable () -> Unit)? = null) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { SevTag(f.sev); Text("  " + f.title, fontWeight = FontWeight.Bold) }
            if (f.where.isNotBlank()) Text(f.where, style = MaterialTheme.typography.bodySmall.copy(textDirection = if (f.where.contains('/') || f.where.contains(':')) TextDirection.Ltr else TextDirection.Content))
            if (f.snippet.isNotBlank()) Text(f.snippet, fontFamily = FontFamily.Monospace, fontSize = 12.sp, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
            extra?.invoke()
        }
    }
}

@Composable
private fun SecurityPage(vm: MainViewModel) {
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Text("فحص يعتمد على المؤشرات (الصلاحيات، مصدر التثبيت، الخدمات المفعّلة، وقائمة برامج التجسس المعروفة). لا يغني عن برنامج حماية متخصص، لكنه يكشف أشهر علامات التجسس.",
                style = MaterialTheme.typography.bodySmall)
            Button({ vm.scanDevice() }, Modifier.fillMaxWidth().padding(vertical = 8.dp), enabled = vm.secProgress == null) { Text("افحص الجهاز") }
            vm.secProgress?.let { Progress("جارٍ فحص التطبيقات…", it) }
        }
        if (vm.sysFindings.isNotEmpty()) item { SectionTitle("إعدادات الجهاز") }
        items(vm.sysFindings) { FindingCard(it) }
        vm.risks?.let { risks ->
            item { SectionTitle(if (risks.isEmpty()) "لم يُعثر على تطبيقات مشبوهة 👌" else "تطبيقات تستحق المراجعة (${risks.size})") }
            items(risks) { r ->
                FindingCard(Finding(if (r.score >= 60) 3 else if (r.score >= 35) 2 else 1, r.label, r.pkg, r.reasons.joinToString("\n• ", "• "))) {
                    Row {
                        TextButton({ DeviceScan.openApp(ctx, r.pkg) }) { Text("الصلاحيات") }
                        TextButton({ DeviceScan.uninstall(ctx, r.pkg) }) { Text("إزالة", color = Warn) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun CodePage(vm: MainViewModel) {
    val ctx = LocalContext.current
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u: Uri? -> if (u != null) vm.scanCode(u) }
    var showApps by remember { mutableStateOf(false) }
    var sev by remember { mutableStateOf(0) }
    val apks = vm.files.filter { it.ext == "apk" }.sortedByDescending { it.date }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Text("يفحص كود مشاريعك (Kotlin وJava وJS وHTML وPython وXML وGradle…) بحثًا عن مفاتيح سرية مكشوفة، واتصالات غير مشفّرة، وإعدادات Manifest الخطرة، وأنماط تسبب الأعطال. ويحلل ملفات APK وتطبيقاتك المثبتة.",
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                Button({ tree.launch(null) }) { Text("اختر مجلد مشروع") }
                OutlinedButton({ showApps = !showApps }) { Text("تطبيقات / APK") }
            }
        }
        vm.apkFindings?.let { fs ->
            item { Row(verticalAlignment = Alignment.CenterVertically) { SectionTitle("نتيجة تحليل التطبيق"); TextButton({ vm.clearApk() }) { Text("إغلاق") } } }
            items(fs) { FindingCard(it) }
        }
        if (showApps) {
            item { SectionTitle("ملفات APK على الجوال (${apks.size})") }
            items(apks.take(50)) { f -> Text(f.name, Modifier.fillMaxWidth().clickable { vm.scanApk(f.path) }.padding(vertical = 8.dp)) }
            item { SectionTitle("التطبيقات المثبتة (غير النظامية)") }
            val pm = ctx.packageManager
            val apps = pm.getInstalledApplications(0).filter { Health.isUserApp(it) }.sortedBy { pm.getApplicationLabel(it).toString() }
            items(apps) { a -> Text(pm.getApplicationLabel(a).toString() + "  ·  " + a.packageName, Modifier.fillMaxWidth().clickable { vm.scanInstalled(a.packageName) }.padding(vertical = 8.dp), maxLines = 1) }
        }
        if (vm.codeFindings == null && vm.codeCount > 0) item { Progress("فُحص ${vm.codeCount} ملف…", null) }
        vm.codeFindings?.let { fs ->
            item {
                val c = IntArray(4).also { a -> fs.forEach { a[it.sev]++ } }
                SectionTitle("فُحص ${vm.codeCount} ملف — خطير ${c[3]}، متوسط ${c[2]}، ملاحظة ${c[1]}")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "الكل", 3 to "خطير", 2 to "متوسط", 1 to "ملاحظة").forEach { (k, l) ->
                        androidx.compose.material3.FilterChip(sev == k, { sev = k }, label = { Text(l) })
                    }
                }
            }
            val shown = fs.filter { sev == 0 || it.sev == sev }
            if (fs.isEmpty()) item { Text("لم يُعثر على مشكلات بهذه القواعد 👌") }
            items(shown.take(800)) { FindingCard(it) }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
internal fun TrashPage(vm: MainViewModel) {
    LaunchedEffect(Unit) { vm.loadTrash() }
    var sel by remember { mutableStateOf(setOf<String>()) }
    var preview by remember { mutableStateOf<com.aszs111.durj.data.Trash.Entry?>(null) }
    preview?.let { e ->
        val name = e.original.substringAfterLast('/')
        val ext = com.aszs111.durj.data.Storage.extOf(name)
        PreviewDialog(com.aszs111.durj.data.FileItem(0, e.stored, name, e.size, e.time, ext, com.aszs111.durj.data.Cats.of(ext)),
            "حُذف من: " + e.original.substringBeforeLast('/').substringAfter("/0/"), "استرجاع إلى مكانه",
            load = { java.io.File(e.stored) }, onRestore = { vm.restore(listOf(e)) }, onClose = { preview = null },
            onLocate = { vm.go(com.aszs111.durj.Loc(null, e.original.substringBeforeLast('/'), e.original)) },
            locateHint = "مكانه الأصلي: " + e.original.substringBeforeLast('/').substringAfter("/emulated/0"))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Text("${vm.trash.size} ملف — ${Fmt.size(vm.trash.sumOf { it.size })}", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chosen = vm.trash.filter { it.stored in sel }.ifEmpty { vm.trash }
            OutlinedButton({ vm.restore(chosen); sel = emptySet() }, enabled = vm.trash.isNotEmpty()) { Text(if (sel.isEmpty()) "استعادة الكل" else "استعادة المحدد") }
            Button({ vm.purge(chosen); sel = emptySet() }, enabled = vm.trash.isNotEmpty()) { Text(if (sel.isEmpty()) "إفراغ السلة" else "حذف المحدد نهائيًا") }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(vm.trash, key = { it.stored }) { e ->
                Row(Modifier.fillMaxWidth().clickable { preview = e }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CheckCircle(e.stored in sel, Modifier.clickable { sel = if (e.stored in sel) sel - e.stored else sel + e.stored })
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Ellip(e.original.substringAfterLast('/'))
                        Ellip("${Fmt.size(e.size)} — حُذف ${Fmt.date(e.time)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(vm: MainViewModel) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(WatchPrefs.enabled(ctx)) }
    var photos by remember { mutableStateOf(WatchPrefs.photos(ctx)) }
    var key by remember { mutableStateOf(AiPrefs.key(ctx)) }
    var model by remember { mutableStateOf(AiPrefs.model(ctx)) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            SectionTitle("نافذة الملفات الجديدة")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("أظهر نافذة خيارات فور تنزيل أي ملف", Modifier.weight(1f))
                Switch(on, { on = it; WatchPrefs.set(ctx, on, photos); WatchPrefs.start(ctx) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("وأيضًا للصور الجديدة ولقطات الشاشة", Modifier.weight(1f))
                Switch(photos, { photos = it; WatchPrefs.set(ctx, on, photos); WatchPrefs.start(ctx) })
            }
            if (!Settings.canDrawOverlays(ctx)) OutlinedButton({
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("اسمح بالظهور فوق التطبيقات (لتظهر النافذة فورًا)") }
            Text("دون هذا الإذن يظهر إشعار تضغطه لفتح النافذة.", style = MaterialTheme.typography.bodySmall)

            SectionTitle("فهرس الملفات")
            Text("يحفظ دُرج قائمة ملفاتك ويعرضها فورًا عند الفتح، ثم يقرأ في الخلفية المجلدات التي تغيّرت فقط. ويعيد القراءة الكاملة مرة كل أسبوع.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ vm.scan(full = true) }, enabled = !vm.scanning, modifier = Modifier.padding(vertical = 6.dp)) {
                Text(if (vm.scanning) "جارٍ الفهرسة…" else "إعادة فهرسة كاملة الآن")
            }

            SectionTitle("فتح الملفات")
            var inApp by remember { mutableStateOf(vm.inApp()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("افتح الصور والفيديو والصوت وPDF داخل دُرج", Modifier.weight(1f))
                Switch(inApp, { inApp = it; vm.setInApp(it) })
            }
            Text("إن أطفأته، يسألك أندرويد عن التطبيق مع خيار «دائمًا» حتى لا يسأل مرة أخرى.", style = MaterialTheme.typography.bodySmall)

            SectionTitle("البحث الذكي — Gemini")
            Text("ضع مفتاح Gemini API من aistudio.google.com/apikey. يُحفظ على جهازك فقط ويُستعمل لفهم طلبات البحث ووصف الصور واستخراج النص منها.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(key, { key = it }, label = { Text("مفتاح API") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(model, { model = it }, label = { Text("النموذج (اكتب auto ليختار دُرج تلقائيًا)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var testMsg by remember { mutableStateOf<String?>(null) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                Button({ AiPrefs.save(ctx, key, model.ifBlank { "auto" }); vm.message = "حُفظت الإعدادات" }) { Text("حفظ") }
                OutlinedButton({
                    AiPrefs.save(ctx, key, model.ifBlank { "auto" }); testMsg = "جارٍ الاختبار…"
                    scope.launch {
                        testMsg = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { "✔ المفتاح يعمل — النموذج: " + com.aszs111.durj.ai.Gemini.test(ctx) }.getOrElse { "✖ " + (it.message ?: "خطأ") }
                        }
                    }
                }) { Text("اختبار المفتاح") }
            }
            testMsg?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("✔")) Green else Warn) } }

            SectionTitle("التحديث")
            val uScope = androidx.compose.runtime.rememberCoroutineScope()
            var uMsg by remember { mutableStateOf<String?>(null) }
            var uBusy by remember { mutableStateOf(false) }
            Text("النسخة المثبتة: " + runCatching { com.aszs111.durj.update.Updater.localVersion(ctx) }.getOrDefault(0L), style = MaterialTheme.typography.bodySmall)
            Button({
                uBusy = true; uMsg = "جارٍ التحقق…"
                uScope.launch {
                    try {
                        val info = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.aszs111.durj.update.Updater.check(ctx) }
                        if (info.remote <= info.local) { uMsg = "عندك أحدث نسخة ✔ (${info.name})"; uBusy = false; return@launch }
                        if (!ctx.packageManager.canRequestPackageInstalls()) {
                            uMsg = "اسمح لدُرج بتثبيت التطبيقات في الصفحة التي ستفتح، ثم ارجع واضغط الزر مرة أخرى."
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            uBusy = false; return@launch
                        }
                        val apk = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.aszs111.durj.update.Updater.download(ctx) { p -> uMsg = "تنزيل ${info.name}… $p٪" }
                        }
                        uMsg = "جارٍ التثبيت… وافق إن طلب منك أندرويد."
                        com.aszs111.durj.update.Updater.install(ctx, apk) { err -> uMsg = err?.let { "✖ $it" } ?: "✔ تم التحديث" }
                    } catch (e: Exception) { uMsg = "✖ ${e.message}" }
                    uBusy = false
                }
            }, enabled = !uBusy, modifier = Modifier.padding(vertical = 6.dp)) { Text("تحقق من التحديث") }
            uMsg?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("✖")) Warn else MaterialTheme.colorScheme.onSurface) } }

            SectionTitle("التنبيهات")
            Text("فحص يومي لامتلاء الذاكرة والملفات غير اللازمة والتحديث الأمني، وتذكير أسبوعي بالذكريات حسب الشروط في قسم «الصور».",
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(40.dp))
        }
    }
}
