package com.aszs111.durj.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.aszs111.durj.MainViewModel
import com.aszs111.durj.cloud.Cloud
import com.aszs111.durj.cloud.CloudFile
import com.aszs111.durj.cloud.CloudPrefs
import com.aszs111.durj.cloud.Dropbox
import com.aszs111.durj.cloud.Drive
import com.aszs111.durj.cloud.Src
import com.aszs111.durj.data.Cats
import com.aszs111.durj.data.Fmt
import kotlinx.coroutines.launch

/** Browse, sort, de-duplicate, download and delete Dropbox / Google Drive files. */
@Composable
fun CloudPane(vm: MainViewModel) {
    val ctx = LocalContext.current
    val s = vm.cloudSrc
    @Suppress("UNUSED_VARIABLE") val ver = vm.cloudVersion
    if (!Cloud.connected(ctx, s)) { ConnectCard(vm, s); return }
    LaunchedEffect(s) { vm.loadCloud(s) }  // saved list at once, then only the changes

    val state = rememberLazyListState()
    val dups = vm.cloudDups
    val ai = vm.aiResult
    val rows: List<Pair<Int, CloudFile?>> = when {
        dups != null -> dups.flatMapIndexed { gi, g -> listOf(gi to null) + g.map { gi to it } }
        ai != null -> { val m = vm.cloudFiles().associateBy { it.item.id }; ai.mapNotNull { m[it.id] }.map { -1 to it } }
        else -> vm.cloudVisible().map { -1 to it }
    }
    val browsing = vm.cloudBrowse && dups == null && ai == null
    val dirRows: List<String> = if (!browsing) emptyList() else if (vm.query.isNotBlank()) vm.cloudMatchFolders(vm.query) else {
        val t = vm.cloudTree()
        val d = t.dirs[(vm.cloudFolder ?: "").lowercase()] ?: emptyList()
        if (vm.sortBy == com.aszs111.durj.SortBy.SIZE) d.sortedByDescending { t.stats[it.lowercase()]?.second ?: 0L } else d
    }
    if (browsing && vm.cloudFolder != null && vm.query.isBlank()) androidx.activity.compose.BackHandler {
        vm.cloudFolder = vm.cloudFolder!!.substringBeforeLast('/', "").ifEmpty { null }
    }
    val total = dirRows.size + rows.size
    var confirmDel by remember { mutableStateOf(false) }
    // a Drive target arrives as "id:<fileId>": find its folder once the list is loaded
    LaunchedEffect(vm.cloud, vm.highlight) {
        val h = vm.highlight ?: return@LaunchedEffect
        if (h.startsWith("id:")) vm.cloudFiles().firstOrNull { it.ref == h.removePrefix("id:") }?.let {
            vm.cloudFolder = it.item.path.substringBeforeLast('/'); vm.highlight = it.item.path
        }
    }
    LaunchedEffect(rows.size, vm.highlight) {
        val h = vm.highlight ?: return@LaunchedEffect
        val i = rows.indexOfFirst { it.second?.item?.path.equals(h, true) }
        if (i >= 0) state.scrollToItem(maxOf(0, dirRows.size + i - 2))
    }

    Column(Modifier.fillMaxSize()) {
        val all = vm.cloudFiles()
        var tools by remember { mutableStateOf(false) }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (dups == null && ai == null) {
                FilterChip(vm.cloudBrowse, { vm.cloudBrowse = true; vm.cat = "الكل" }, label = { Text("📁 المجلدات") })
                FilterChip(!vm.cloudBrowse, { vm.cloudBrowse = false; vm.cloudFolder = null }, label = { Text("كل الملفات") })
            }
            Text("${all.size} ملف — ${Fmt.size(all.sumOf { it.item.size })}", style = MaterialTheme.typography.bodySmall)
            androidx.compose.foundation.layout.Box {
                TextButton({ tools = true }) { Text("أدوات ▾") }
                androidx.compose.material3.DropdownMenu(tools, { tools = false }) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("المكررات (بالمحتوى)") }, onClick = { tools = false; vm.findCloudDups(false) })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("المكررات بالاسم والحجم") }, onClick = { tools = false; vm.findCloudDups(true) })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("ما له نسخة على الجوال") }, onClick = { tools = false; vm.showBackedUp() })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("تحديث القائمة (الجديد فقط)") }, onClick = { tools = false; vm.loadCloud() })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("إعادة جلب كاملة") }, onClick = { tools = false; vm.loadCloud(full = true) })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("فصل الحساب") }, onClick = { tools = false; CloudPrefs.disconnect(ctx, s); vm.cloudChanged() })
                }
            }
        }
        vm.cloudLoading?.let { Progress(if (vm.cloudRefreshing) "تحديث ${s.label} في الخلفية… (القائمة من آخر مرة)" else "جارٍ جلب قائمة ${s.label} كاملة… $it", null) }
        if (browsing && vm.query.isNotBlank()) Text("نتائج «${vm.query}» في كل ${s.label}: ${dirRows.size} مجلد، ${rows.size} ملف",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
        else if (browsing) CloudBreadcrumb(s.label, vm.cloudFolder) { vm.cloudFolder = it; vm.highlight = null }
        else vm.cloudFolder?.let { dir -> FolderBar("${s.label}:${dir.ifEmpty { "/" }}",
            onUp = { vm.cloudFolder = dir.substringBeforeLast('/', "").ifEmpty { null } },
            onClose = { vm.cloudFolder = null; vm.highlight = null }) }
        vm.transfer?.let { Progress(it, null) }
        if (dups != null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("${dups.size} مجموعة — يمكن توفير ${Fmt.size(dups.sumOf { g -> g.drop(1).sumOf { it.item.size } })}")
            OutlinedButton({ vm.cloudAutoSelect(true) }) { Text("أبقِ الأقدم") }
            OutlinedButton({ vm.cloudAutoSelect(false) }) { Text("أبقِ أقصر مسار") }
            TextButton({ vm.clearCloudDups() }) { Text("رجوع للقائمة") }
        }
        if (dups == null && !browsing) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val counts = all.groupingBy { it.item.cat }.eachCount()
            (listOf("الكل") + Cats.all.filter { (counts[it] ?: 0) > 0 }).forEach { c ->
                FilterChip(vm.cat == c, { vm.cat = c }, label = { Text(if (c == "الكل") "الكل" else "$c ${counts[c]}") })
            }
        }
        if (dups != null && dups.isEmpty()) Text("لا توجد ملفات مكررة في ${s.label} 👌", Modifier.padding(20.dp))
        if (dups == null && total == 0 && vm.cloudLoading == null && vm.cloudFiles().isNotEmpty()) Column(Modifier.padding(16.dp)) {
            Text(if (vm.query.isNotBlank()) "لا يوجد في ${s.label} ملف في اسمه «${vm.query}»." else "لا توجد نتائج لهذا البحث أو التصفية.")
            OutlinedButton({ vm.query = ""; vm.clearAi(); vm.cat = "الكل"; vm.cloudFolder = null }, Modifier.padding(top = 8.dp)) { Text("مسح البحث وعرض كل الملفات") }
        }
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().dragSelect(state, vm.cloudSel, { i -> rows.getOrNull(i - dirRows.size)?.second?.item?.id }) { vm.cloudSel = it }, state = state) {
            items(dirRows.size, key = { i -> "d" + dirRows[i] }) { i ->
                val d = dirRows[i]
                FolderRow(if (vm.query.isNotBlank()) d else d.substringAfterLast('/'), vm.cloudTree().stats[d.lowercase()]) {
                    vm.query = ""; vm.cloudFolder = d; vm.highlight = null
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
            items(rows.size, key = { i -> rows[i].second?.item?.id?.let { "c$it" } ?: "h${rows[i].first}" }) { i ->
                val (gi, f) = rows[i]
                if (f == null) {
                    val g = dups!![gi]
                    Text("مجموعة ${gi + 1} — ${g.size} ملفات — ${Fmt.size(g[0].item.size)}", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp))
                } else {
                    val id = f.item.id
                    FileRow(f.item, id in vm.cloudSel, vm.cloudSel.isNotEmpty() || dups != null,
                        onTap = { if (f.item.ext.lowercase() in com.aszs111.durj.transfer.Share.BOOK) vm.bookAsk = f else vm.openCloud(f) },
                        onCheck = { vm.cloudSel = if (id in vm.cloudSel) vm.cloudSel - id else vm.cloudSel + id },
                        mark = f.item.path.equals(vm.highlight, true))
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
        FastScroller(state, total, name = { i -> if (i < dirRows.size) "📁 " + dirRows[i].substringAfterLast('/') else rows.getOrNull(i - dirRows.size)?.second?.item?.name }) { i -> if (i < dirRows.size) dirRows[i].substringAfterLast('/').take(1) else sortLabel(rows.getOrNull(i - dirRows.size)?.second?.item, vm.sortBy) }
        }
        vm.bookAsk?.let { b ->
            AlertDialog(onDismissRequest = { vm.bookAsk = null },
                title = { Text(b.item.name) },
                text = { Text("كتاب ${Fmt.size(b.item.size)}. ماذا تريد؟") },
                confirmButton = { Button({ vm.bookAsk = null; vm.readCloudInMaqruat(listOf(b)) }) { Text("اقرأ في مقروءات") } },
                dismissButton = { TextButton({ vm.bookAsk = null; vm.openCloud(b) }) { Text("افتح عاديًّا") } })
        }
        if (vm.cloudSel.isNotEmpty()) {
            val m = all.associateBy { it.item.id }
            val sel = vm.cloudSel.mapNotNull { m[it] }
            Surface(tonalElevation = 6.dp, shadowElevation = 8.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${sel.size} محدد — ${Fmt.size(sel.sumOf { it.item.size })}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 6.dp),
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton({ vm.readCloudInMaqruat() }) { Icon(Icons.AutoMirrored.Filled.MenuBook, null); Text(" مقروءات") }
                    IconButton({ vm.downloadCloudSelected() }) { Icon(Icons.Default.Download, "تنزيل للجوال", tint = MaterialTheme.colorScheme.primary) }
                    IconButton({ confirmDel = true }) { Icon(Icons.Default.Delete, "حذف", tint = Warn) }
                    IconButton({ vm.cloudSel = rows.mapNotNull { it.second?.item?.id }.toSet() }) { Icon(Icons.Default.SelectAll, "تحديد الكل") }
                    IconButton({ vm.cloudSel = emptySet() }) { Icon(Icons.Default.Close, "إلغاء") }
                }
            }
        }
    }
    if (confirmDel) AlertDialog(onDismissRequest = { confirmDel = false },
        title = { Text("حذف من ${s.label}؟") },
        text = { Text("${vm.cloudSel.size} ملف ستُنقل إلى سلة ${s.label}، ويمكن استعادتها من موقعها خلال 30 يومًا.") },
        confirmButton = { Button({ vm.deleteCloudSelected(); confirmDel = false }) { Text("حذف") } },
        dismissButton = { TextButton({ confirmDel = false }) { Text("إلغاء") } })
}

@Composable
private fun ConnectCard(vm: MainViewModel, s: Src) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val driveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        busy = false
        try {
            val res = Drive.resultFromIntent(ctx, r.data)
            if (res.accessToken != null) { CloudPrefs.setDrive(ctx, true); vm.cloudChanged(); vm.loadCloud(Src.DRIVE) }
        } catch (e: Exception) { vm.message = "لم يتم ربط Google Drive: ${e.message}" }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("ربط ${s.label}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                if (s == Src.DROPBOX) {
                    var key by remember { mutableStateOf(CloudPrefs.dbxKey(ctx)) }
                    Text("مرة واحدة فقط: أنشئ تطبيقًا في Dropbox من نوع Full Dropbox، وفعّل الصلاحيات files.metadata.read وfiles.content.read وfiles.content.write، وأضف عنوان إعادة التوجيه التالي، ثم الصق App key هنا.",
                        style = MaterialTheme.typography.bodyMedium)
                    Text(Dropbox.REDIRECT, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr), color = MaterialTheme.colorScheme.primary)
                    TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.dropbox.com/developers/apps")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                        Text("فتح صفحة تطبيقات Dropbox للمطورين")
                    }
                    OutlinedTextField(key, { key = it }, label = { Text("App key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button({
                        CloudPrefs.setDbxKey(ctx, key); busy = true
                        scope.launch {
                            try { Dropbox.connect(ctx as Activity); vm.cloudChanged(); vm.loadCloud(Src.DROPBOX) }
                            catch (e: Exception) { vm.message = "لم يتم ربط Dropbox: ${e.message}" }
                            busy = false
                        }
                    }, enabled = key.isNotBlank() && !busy, modifier = Modifier.padding(top = 8.dp)) { Text(if (busy) "بانتظار الموافقة في المتصفح…" else "ربط Dropbox") }
                } else {
                    Text("اضغط «ربط» واختر حسابك في Google ثم وافق على الوصول إلى Drive. (يتطلب إعداد مشروع Google Cloud مرة واحدة كما في ملف README.)",
                        style = MaterialTheme.typography.bodyMedium)
                    Button({
                        busy = true
                        Drive.authorize(ctx as Activity).addOnSuccessListener { r ->
                            if (r.hasResolution()) driveLauncher.launch(IntentSenderRequest.Builder(r.pendingIntent!!.intentSender).build())
                            else { busy = false; CloudPrefs.setDrive(ctx, true); vm.cloudChanged(); vm.loadCloud(Src.DRIVE) }
                        }.addOnFailureListener { e -> busy = false; vm.message = "لم يتم ربط Google Drive: ${e.message}" }
                    }, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) { Text("ربط Google Drive") }
                }
            }
        }
    }
}

/** Dialog used from the phone's selection bar: upload selected files to a cloud. */
@Composable
fun UploadDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val sources = Src.entries.filter { Cloud.connected(ctx, it) }
    var folder by remember { mutableStateOf("دُرج") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("رفع ${vm.selected.size} ملف إلى السحابة") },
        text = {
            Column {
                if (sources.isEmpty()) Text("لم تربط أي حساب بعد. افتح «الملفات» ← Dropbox أو Google Drive واربطه.")
                OutlinedTextField(folder, { folder = it }, label = { Text("اسم المجلد في السحابة") }, singleLine = true)
                sources.forEach { s -> Button({ vm.uploadSelected(s, folder); onDismiss() }, Modifier.fillMaxWidth().padding(top = 6.dp)) { Text("إلى ${s.label}") } }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("إلغاء") } })
}


/** 🏠 › Dropbox › folder › sub-folder — each part is clickable. */
@Composable
fun CloudBreadcrumb(label: String, dir: String?, go: (String?) -> Unit) {
    val parts = (dir ?: "").split('/').filter { it.isNotEmpty() }
    val scroll = rememberScrollState()
    LaunchedEffect(dir) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).horizontalScroll(scroll).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("☁ $label", Modifier.clickable { go(null) }.padding(horizontal = 6.dp), fontWeight = if (parts.isEmpty()) FontWeight.Bold else FontWeight.Normal)
        var acc = ""
        parts.forEachIndexed { i, p ->
            acc = "$acc/$p"; val target = acc
            Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(p, Modifier.clickable { go(target) }.padding(horizontal = 6.dp), fontWeight = if (i == parts.lastIndex) FontWeight.Bold else FontWeight.Normal)
        }
    }
}
