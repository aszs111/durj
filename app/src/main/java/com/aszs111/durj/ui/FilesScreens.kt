package com.aszs111.durj.ui

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.aszs111.durj.MainViewModel
import com.aszs111.durj.SortBy
import com.aszs111.durj.data.Cats
import com.aszs111.durj.data.DupMode
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Fmt
import com.aszs111.durj.data.Storage
import com.aszs111.durj.transfer.Share
import java.io.File

@Composable
fun FilesScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val list = vm.visible()
    val state = rememberLazyListState()
    var aiMode by remember { mutableStateOf(false) }
    var useGemini by remember { mutableStateOf(com.aszs111.durj.ai.AiPrefs.key(ctx).isNotBlank()) }
    var aiText by remember { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    val source = vm.source
    var peek by remember { mutableStateOf<Long?>(null) }
    PeekHost(vm, peek) { peek = null }
    LaunchedEffect(vm.goTo) { vm.goTo?.let { aiMode = false; vm.goTo = null } }
    LaunchedEffect(list, vm.highlight) {
        val h = vm.highlight ?: return@LaunchedEffect
        val i = list.indexOfFirst { it.path == h || it.name == h }
        if (i >= 0) state.scrollToItem(maxOf(0, i - 2))
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(source == null, { vm.source = null; vm.query = ""; vm.clearAi(); vm.cloudSel = emptySet() }, label = { Text("الجوال") })
            com.aszs111.durj.cloud.Src.entries.forEach { s ->
                FilterChip(source == s, { vm.source = s; vm.cloudSrc = s; vm.cat = "الكل"; vm.query = ""; vm.clearAi(); vm.cloudFolder = null; vm.cloudSel = emptySet(); vm.selected = emptySet() }, label = { Text(s.label) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!aiMode) OutlinedTextField(vm.query, { vm.query = it }, Modifier.weight(1f), placeholder = { Text("بحث في أسماء الملفات") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
            else OutlinedTextField(aiText, { aiText = it }, Modifier.weight(1f), placeholder = { Text("صف ما تبحث عنه… مثل: صور البحر الصيف الماضي") },
                leadingIcon = { Icon(Icons.Default.AutoAwesome, null) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.aiSearch(aiText, useGemini) }))
            IconButton({ aiMode = !aiMode; if (!aiMode) vm.clearAi() }) {
                Icon(if (aiMode) Icons.Default.Close else Icons.Default.AutoAwesome, "البحث الذكي", tint = MaterialTheme.colorScheme.primary)
            }
            Box {
                IconButton({ sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "فرز") }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    SortBy.entries.forEach { s ->
                        DropdownMenuItem(text = { Text((if (vm.sortBy == s) "● " else "") + s.label) }, onClick = { vm.sortBy = s; vm.desc = s == SortBy.SIZE || s == SortBy.DATE; sortMenu = false })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(if (vm.desc) "تنازلي ↓ (اضغط للعكس)" else "تصاعدي ↑ (اضغط للعكس)") }, onClick = { vm.desc = !vm.desc; sortMenu = false })
                }
            }
        }
        if (source == null && !aiMode) Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(vm.browse, { vm.browse = true; vm.cat = "الكل" }, label = { Text("📁 المجلدات") })
            FilterChip(!vm.browse, { vm.browse = false; vm.folder = null }, label = { Text("كل الملفات") })
            if (vm.browse && vm.folder != null) FilterChip(vm.showHidden, { vm.showHidden = !vm.showHidden }, label = { Text("المخفية") })
        }
        if (source != null) CloudPane(vm)
        else if (vm.browse && !aiMode && vm.aiResult == null) Column(Modifier.weight(1f)) {
            val dir = vm.folder
            if (vm.query.isNotBlank()) {
                Text("نتائج «${vm.query}» في كل الجوال: ${vm.matchFolders(vm.query).size} مجلد، ${list.size} ملف",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                FolderContents(vm, null, list, onPeek = { peek = it })
                SelectionBar(vm) { vm.selected = list.map { it.id }.toSet() }
            } else if (dir == null) BrowseHome(vm)
            else {
                Breadcrumb(vm, dir)
                FolderContents(vm, dir, list, onPeek = { peek = it })
                SelectionBar(vm) { vm.selected = list.map { it.id }.toSet() }
            }
        }
        else Column(Modifier.weight(1f)) {
        vm.folder?.let { dir -> FolderBar(dir.substringAfter("/emulated/0").ifEmpty { "/" },
            onUp = { val up = dir.substringBeforeLast('/'); vm.folder = if (up.length > 1 && !up.endsWith("/emulated")) up else null },
            onClose = { vm.folder = null; vm.highlight = null }) }
        if (!aiMode && vm.aiExplain.isNotBlank()) Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(vm.aiExplain, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            TextButton({ vm.clearAi() }) { Text("إلغاء") }
        }
        if (aiMode) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Switch(useGemini, { useGemini = it }); Spacer(Modifier.padding(4.dp))
                Text(if (useGemini) "Gemini (يفهم الطلبات الطويلة)" else "على الجهاز دون إنترنت", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton({ vm.aiSearch(aiText, useGemini) }, enabled = !vm.aiBusy) { Text(if (vm.aiBusy) "جارٍ…" else "ابحث") }
            }
            val lp = vm.labelProgress
            if (lp != null) Progress("فهرسة محتوى الصور: ${lp.first} من ${lp.second}", lp.first.toFloat() / lp.second.coerceAtLeast(1))
            else Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("صور مفهرسة: ${vm.labelCount()}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton({ vm.buildLabels() }) { Text("فهرسة الصور الجديدة") }
            }
            vm.aiError?.let { Text("⚠ $it", color = Warn, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp)) }
            if (vm.aiExplain.isNotBlank()) Text("${vm.aiExplain} — ${list.size} نتيجة", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 12.dp))
        } else if (!vm.browse || source != null) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val counts = vm.files.groupingBy { it.cat }.eachCount()
                (listOf("الكل") + Cats.all.filter { (counts[it] ?: 0) > 0 }).forEach { c ->
                    FilterChip(vm.cat == c, { vm.cat = c }, label = { Text(if (c == "الكل") "الكل ${vm.files.size}" else "$c ${counts[c]}") })
                }
            }
        }
        if (!aiMode && vm.query.isNotBlank() && list.isEmpty() && !vm.scanning) Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("لا يوجد ملف في اسمه «${vm.query}».", style = MaterialTheme.typography.bodyMedium)
            Button({ aiText = vm.query; vm.query = ""; aiMode = true; vm.aiSearch(aiText, useGemini) }, Modifier.padding(top = 8.dp)) {
                Text("✨ ابحث بحثًا ذكيًا عن «${vm.query}»")
            }
            Text("البحث الذكي يفهم مثل: صور هذا الشهر، فيديو واتساب، كتب PDF الكبيرة، صور 2024.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
        if (vm.scanning) Progress(if (vm.refreshing) "تحديث في الخلفية… (القائمة المعروضة من آخر مرة)" else "جارٍ قراءة الملفات أول مرة… ${vm.scanCount}", null)
        vm.transfer?.let { Progress(it, null) }
        Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().dragSelect(state, vm.selected, { i -> list.getOrNull(i)?.id }, onPeek = { peek = it }) { vm.selected = it }, state = state) {
            items(list, key = { it.id }) { f ->
                FileRow(f, f.id in vm.selected, vm.selected.isNotEmpty(), onTap = { vm.view(f, list) },
                    onCheck = { vm.selected = if (f.id in vm.selected) vm.selected - f.id else vm.selected + f.id },
                    mark = vm.highlight != null && (f.path == vm.highlight || f.name == vm.highlight))
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
        FastScroller(state, list.size, name = { i -> list.getOrNull(i)?.name }) { i -> sortLabel(list.getOrNull(i), vm.sortBy) }
        }
        SelectionBar(vm) { vm.selected = list.map { it.id }.toSet() }
        }
    }
}

@Composable
fun SelectionBar(vm: MainViewModel, extra: (@Composable () -> Unit)? = null, selectAll: () -> Unit) {
    val ctx = LocalContext.current
    if (vm.selected.isEmpty()) return
    var confirm by remember { mutableStateOf<String?>(null) }
    var moveDlg by remember { mutableStateOf(false) }
    var renameDlg by remember { mutableStateOf(false) }
    var uploadDlg by remember { mutableStateOf(false) }
    val sel = vm.selectedFiles()
    Surface(tonalElevation = 6.dp, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${sel.size} محدد — ${Fmt.size(sel.sumOf { it.size })}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 6.dp))
                IconButton(selectAll) { Icon(Icons.Default.SelectAll, "تحديد الكل") }
                IconButton({ vm.selected = emptySet() }) { Icon(Icons.Default.Close, "إلغاء") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (sel.all { Share.isBook(it.file) }) Act(Icons.AutoMirrored.Filled.MenuBook, "اقرأ في مقروءات") { vm.readInMaqruat(sel.map { it.file }) }
                Act(Icons.Default.Share, "مشاركة") { Share.share(ctx, sel.map { it.file }) }
                Act(Icons.Default.Bluetooth, "بلوتوث") { Share.bluetooth(ctx, sel.map { it.file }) }
                Act(Icons.Default.DriveFileMove, "نقل/نسخ") { moveDlg = true }
                Act(Icons.Default.CloudUpload, "للسحابة") { uploadDlg = true }
                if (sel.size == 1) Act(Icons.Default.Edit, "تسمية") { renameDlg = true }
                Act(Icons.Default.Delete, "للسلة") { confirm = "trash" }
                Act(Icons.Default.DeleteForever, "حذف نهائي") { confirm = "forever" }
                extra?.invoke()
            }
        }
    }
    confirm?.let { kind ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(if (kind == "trash") "نقل إلى سلة المحذوفات؟" else "حذف نهائي؟") },
            text = { Text(if (kind == "trash") "${sel.size} ملف (${Fmt.size(sel.sumOf { it.size })}). يمكنك استعادتها من السلة لاحقًا."
                else "${sel.size} ملف (${Fmt.size(sel.sumOf { it.size })}) ستُحذف ولا يمكن استعادتها.") },
            confirmButton = { Button({ if (kind == "trash") vm.trashSelected() else vm.deleteSelectedForever(); confirm = null }) { Text("تأكيد") } },
            dismissButton = { TextButton({ confirm = null }) { Text("إلغاء") } })
    }
    if (uploadDlg) UploadDialog(vm) { uploadDlg = false }
    if (moveDlg) MoveDialog(onDismiss = { moveDlg = false }) { dir, copy -> vm.moveSelected(dir, copy); moveDlg = false }
    if (renameDlg && sel.size == 1) {
        var name by remember { mutableStateOf(sel[0].name) }
        AlertDialog(onDismissRequest = { renameDlg = false }, title = { Text("إعادة تسمية") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { Button({ vm.rename(sel[0], name); renameDlg = false }, enabled = name.isNotBlank()) { Text("حفظ") } },
            dismissButton = { TextButton({ renameDlg = false }) { Text("إلغاء") } })
    }
}

@Composable
fun Act(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

fun commonFolders(ctx: android.content.Context): List<Pair<String, String>> {
    val r = Environment.getExternalStorageDirectory().absolutePath
    val base = listOf("التنزيلات" to "$r/Download", "المستندات" to "$r/Documents", "الصور" to "$r/Pictures", "الكاميرا" to "$r/DCIM/Camera",
        "الفيديو" to "$r/Movies", "الموسيقى" to "$r/Music", "الكتب" to "$r/Documents/كتب", "التطبيقات (APK)" to "$r/Download/APK")
    val sd = Storage.roots(ctx).drop(1).map { "بطاقة الذاكرة" to it.path }
    return base + sd
}

@Composable
fun MoveDialog(onDismiss: () -> Unit, onPick: (String, Boolean) -> Unit) {
    val ctx = LocalContext.current
    var copy by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (copy) "نسخ إلى" else "نقل إلى") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) { Switch(copy, { copy = it }); Text("  نسخ بدل النقل") }
                commonFolders(ctx).forEach { (l, p) ->
                    Text(l, Modifier.fillMaxWidth().clickable { onPick(p, copy) }.padding(vertical = 8.dp))
                }
                OutlinedTextField(custom, { custom = it }, label = { Text("مجلد جديد داخل التنزيلات") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton({ onPick(File(Environment.getExternalStorageDirectory(), "Download/${custom.trim()}").absolutePath, copy) }, enabled = custom.isNotBlank()) { Text("إلى المجلد الجديد") }
        },
        dismissButton = { TextButton(onDismiss) { Text("إلغاء") } })
}

@Composable
fun DupsScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val state = rememberLazyListState()
    val groups = vm.groups
    var peek by remember { mutableStateOf<Long?>(null) }
    PeekHost(vm, peek) { peek = null }
    // flatten to rows: header (null id) + files
    val rows: List<Pair<Int, FileItem?>> = remember(groups) {
        groups?.flatMapIndexed { gi, g -> listOf(gi to null) + g.map { gi to it } } ?: emptyList()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DupMode.entries.forEach { m -> FilterChip(vm.dupMode == m, { vm.dupMode = m }, label = { Text(m.label) }) }
        }
        if (vm.dupMode == DupMode.IMAGE) Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("درجة التشابه ${vm.threshold}  ")
            Slider(vm.threshold.toFloat(), { vm.threshold = it.toInt() }, valueRange = 0f..16f, steps = 15, modifier = Modifier.weight(1f))
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button({ vm.findDups() }, enabled = vm.dupProgress == null && !vm.scanning) { Text("ابدأ الفحص") }
            Spacer(Modifier.padding(6.dp))
            if (groups != null) Text("${groups.size} مجموعة — يمكن توفير ${Fmt.size(vm.dupWaste())}", style = MaterialTheme.typography.bodyMedium)
        }
        vm.dupProgress?.let { Progress("جارٍ المقارنة…", it) }
        if (groups != null && groups.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("حدد الزائد وأبقِ:")
                listOf("old" to "الأقدم", "new" to "الأحدث", "short" to "أقصر مسار", "big" to "الأكبر").forEach { (k, l) ->
                    OutlinedButton({ vm.autoSelect(k) }) { Text(l) }
                }
            }
            if (vm.dupMode != DupMode.HASH) Text(if (vm.dupMode == DupMode.NAME) "الكشف بالاسم والحجم تقريبي؛ للتأكد استعمل «بالمحتوى»." else "الصور المتشابهة ليست نسخًا متطابقة بالضرورة؛ راجعها قبل الحذف.",
                style = MaterialTheme.typography.bodySmall, color = Warn, modifier = Modifier.padding(horizontal = 12.dp))
        }
        if (groups != null && groups.isEmpty()) Text("لا توجد ملفات مكررة 👌", Modifier.padding(24.dp))
        Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().dragSelect(state, vm.selected, { i -> rows.getOrNull(i)?.second?.id }, onPeek = { peek = it }) { vm.selected = it }, state = state) {
            items(rows.size, key = { i -> rows[i].second?.id?.let { "f$it" } ?: "h${rows[i].first}" }) { i ->
                val (gi, f) = rows[i]
                if (f == null) {
                    val g = groups!![gi]
                    Text("مجموعة ${gi + 1} — ${g.size} ملفات — ${Fmt.size(g[0].size)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(start = 12.dp, top = 12.dp, bottom = 4.dp))
                } else FileRow(f, f.id in vm.selected, true, onTap = { vm.view(f, rows.mapNotNull { it.second }) },
                    onCheck = { vm.selected = if (f.id in vm.selected) vm.selected - f.id else vm.selected + f.id })
            }
        }
        FastScroller(state, rows.size, name = { i -> rows.getOrNull(i)?.second?.name }) { i -> "مجموعة ${(rows.getOrNull(i)?.first ?: 0) + 1}" }
        }
        SelectionBar(vm) { vm.selected = rows.mapNotNull { it.second?.id }.toSet() }
    }
}


/** Long-press card + in-app viewer for local files. */
@Composable
fun PeekHost(vm: MainViewModel, peek: Long?, close: () -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf<FileItem?>(null) }
    val item = peek?.let { vm.byId[it] }
    if (item != null) PeekCard(item, item.id in vm.selected,
        onOpen = { open = item; close() },
        onSelect = { vm.selected = if (item.id in vm.selected) vm.selected - item.id else vm.selected + item.id },
        onShare = { Share.share(ctx, listOf(item.file)) },
        onTrash = { vm.selected = setOf(item.id); vm.trashSelected() },
        onDismiss = close, onRead = { vm.readInMaqruat(listOf(item.file)) })
    open?.let { f -> PreviewDialog(f, "", null, load = { f.file }, onRestore = {}, onClose = { open = null }) }
}


/** Shows the folder being browsed, with "up" and "close" buttons. */
@Composable
fun FolderBar(path: String, onUp: () -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("📁", Modifier.padding(horizontal = 4.dp))
        Ellip(path, style = MaterialTheme.typography.bodyMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr), modifier = Modifier.weight(1f))
        TextButton(onUp) { Text("⬆ الأعلى") }
        IconButton(onClose) { Icon(Icons.Default.Close, "إغلاق المجلد") }
    }
}
