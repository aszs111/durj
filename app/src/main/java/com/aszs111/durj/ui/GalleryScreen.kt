package com.aszs111.durj.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aszs111.durj.MainViewModel
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.media.Gallery
import com.aszs111.durj.media.MemoryRule
import com.aszs111.durj.media.RuleType
import com.aszs111.durj.transfer.Share
import java.util.Calendar

/** Photos & videos sorted by date / place / person / faces, plus weekly memory rules. */
@Composable
fun GalleryScreen(vm: MainViewModel, openRule: Long?) {
    val ctx = LocalContext.current
    val v = vm.galleryVersion
    val idx = remember(v, vm.files) { Gallery.load(ctx) }
    val media = remember(v, vm.files) { vm.files.filter { Gallery.isMedia(it) } }
    var mode by remember { mutableStateOf(if (openRule != null) "memories" else "date") }
    var filter by remember { mutableStateOf<String?>(null) }
    var tagDlg by remember { mutableStateOf(false) }
    var ruleDlg by remember { mutableStateOf(false) }
    var shownRule by remember { mutableStateOf(openRule) }
    var ruleTick by remember { mutableStateOf(0) }
    var peek by remember { mutableStateOf<Long?>(null) }
    PeekHost(vm, peek) { peek = null }
    val state = rememberLazyListState()

    fun taken(f: FileItem) = idx[f.path]?.taken?.takeIf { it > 0 } ?: f.date
    val cal = Calendar.getInstance()
    fun ym(t: Long): String { cal.timeInMillis = t; return "${cal.get(Calendar.YEAR)} / ${cal.get(Calendar.MONTH) + 1}" }

    val groups: List<Pair<String, List<FileItem>>> = remember(mode, v, media, shownRule) {
        when (mode) {
            "date" -> media.sortedByDescending { taken(it) }.groupBy { ym(taken(it)) }.toList()
            "place" -> media.filter { !idx[it.path]?.place.isNullOrBlank() }.groupBy { idx[it.path]!!.place }.toList().sortedByDescending { it.second.size }
            "people" -> media.flatMap { f -> (idx[f.path]?.tags ?: emptySet<String>()).map { it to f } }.groupBy({ it.first }, { it.second }).toList()
            "faces" -> listOf("صور فيها وجوه" to media.filter { (idx[it.path]?.faces ?: 0) > 0 }.sortedByDescending { taken(it) })
            "memories" -> {
                val r = Gallery.rules(ctx).firstOrNull { it.id == shownRule }
                if (r == null) emptyList() else {
                    val paths = Gallery.matches(ctx, r).toSet()
                    listOf(Gallery.ruleTitle(r) to media.filter { it.path in paths })
                }
            }
            else -> emptyList()
        }
    }
    val shown = filter?.let { k -> groups.filter { it.first == k } } ?: groups
    val rows: List<Pair<String, FileItem?>> = shown.flatMap { (k, l) -> listOf(k to null) + l.map { k to it } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("date" to "حسب التاريخ", "place" to "حسب المكان", "people" to "الأشخاص", "faces" to "فيها وجوه", "memories" to "الذكريات").forEach { (k, l) ->
                FilterChip(mode == k, { mode = k; filter = null }, label = { Text(l) })
            }
        }
        vm.galleryProgress?.let { (a, b) -> Progress("فهرسة الصور والفيديو (التاريخ والمكان والوجوه): $a من $b", a.toFloat() / b.coerceAtLeast(1)) }
            ?: Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("مفهرس ${idx.size} من ${media.size}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton({ vm.buildGallery() }) { Text("فهرسة الجديد") }
            }

        if (mode == "memories") {
            Card(Modifier.fillMaxWidth().padding(10.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("شروط التذكير الأسبوعي", fontWeight = FontWeight.Bold)
                    Text("كل أسبوع يرسل دُرج تنبيهًا بمجموعة صور تطابق أحد هذه الشروط بالتناوب.", style = MaterialTheme.typography.bodySmall)
                    var rules by remember(v, ruleTick) { mutableStateOf(Gallery.rules(ctx)) }
                    rules.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(Gallery.ruleTitle(r), Modifier.weight(1f).clickable { shownRule = r.id }.padding(vertical = 6.dp),
                                color = if (shownRule == r.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            IconButton({ rules = rules - r; Gallery.saveRules(ctx, rules) }) { Icon(Icons.Default.Delete, "حذف") }
                        }
                    }
                    TextButton({ ruleDlg = true }) { Text("+ إضافة شرط") }
                }
            }
        } else if (groups.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(filter == null, { filter = null }, label = { Text("الكل") })
                groups.take(40).forEach { (k, l) -> FilterChip(filter == k, { filter = k }, label = { Text("$k (${l.size})") }) }
            }
        }
        if (mode == "people" && groups.isEmpty()) Text("حدد صور شخص بالسحب (من «فيها وجوه» أو «حسب التاريخ») ثم اضغط «وسم شخص» واكتب اسمه.",
            Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
        if (mode == "place" && groups.isEmpty() && idx.isNotEmpty()) Text("لا توجد صور تحمل موقع التصوير. فعّل «حفظ الموقع» في إعدادات الكاميرا.", Modifier.padding(16.dp))

        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().dragSelect(state, vm.selected, { i -> rows.getOrNull(i)?.second?.id }, onPeek = { peek = it }) { vm.selected = it }, state = state) {
            items(rows.size, key = { i -> rows[i].second?.let { "f${it.id}" } ?: "h${rows[i].first}" }) { i ->
                val (k, f) = rows[i]
                if (f == null) Text(k, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp))
                else {
                    FileRow(f, f.id in vm.selected, vm.selected.isNotEmpty(), onTap = { vm.view(f, rows.mapNotNull { it.second }) },
                        onCheck = { vm.selected = if (f.id in vm.selected) vm.selected - f.id else vm.selected + f.id })
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
        FastScroller(state, rows.size) { i -> rows.getOrNull(i)?.first }
        }
        SelectionBar(vm, extra = { Act(Icons.Default.Person, "وسم شخص") { tagDlg = true } }) { vm.selected = rows.mapNotNull { it.second?.id }.toSet() }
    }

    if (tagDlg) {
        var name by remember { mutableStateOf("") }
        val known = Gallery.people(ctx).map { it.first }
        AlertDialog(onDismissRequest = { tagDlg = false }, title = { Text("من في هذه الصور؟") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("اسم الشخص") }, singleLine = true)
                    Row(Modifier.horizontalScroll(rememberScrollState())) { known.forEach { n -> TextButton({ name = n }) { Text(n) } } }
                }
            },
            confirmButton = { Button({ vm.tagSelected(name); tagDlg = false }, enabled = name.isNotBlank()) { Text("حفظ") } },
            dismissButton = { TextButton({ tagDlg = false }) { Text("إلغاء") } })
    }

    if (ruleDlg) {
        var type by remember { mutableStateOf(RuleType.PERSON) }
        var value by remember { mutableStateOf("") }
        val suggestions = when (type) {
            RuleType.PERSON -> Gallery.people(ctx).map { it.first }
            RuleType.PLACE -> Gallery.places(ctx).map { it.first }.take(15)
            else -> emptyList()
        }
        AlertDialog(onDismissRequest = { ruleDlg = false }, title = { Text("شرط تذكير جديد") },
            text = {
                Column {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RuleType.entries.forEach { t -> FilterChip(type == t, { type = t; value = "" }, label = { Text(t.label) }) }
                    }
                    if (type != RuleType.THIS_WEEK) OutlinedTextField(value, { value = it }, singleLine = true,
                        label = { Text(when (type) { RuleType.PERSON -> "اسم الشخص"; RuleType.PLACE -> "اسم المكان (مثل مكة)"; else -> "التاريخ: 12-25 كل سنة، أو 2024-12-25" }) })
                    Row(Modifier.horizontalScroll(rememberScrollState())) { suggestions.forEach { s -> TextButton({ value = s }) { Text(s) } } }
                }
            },
            confirmButton = {
                Button({
                    val list = Gallery.rules(ctx) + MemoryRule(System.currentTimeMillis(), type, value.trim())
                    Gallery.saveRules(ctx, list); Gallery.schedule(ctx); shownRule = list.last().id; ruleTick++; ruleDlg = false
                }, enabled = type == RuleType.THIS_WEEK || value.isNotBlank()) { Text("إضافة") }
            },
            dismissButton = { TextButton({ ruleDlg = false }) { Text("إلغاء") } })
    }
}
