package com.aszs111.durj.ui

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aszs111.durj.MainViewModel
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Fmt
import com.aszs111.durj.data.Storage
import com.aszs111.durj.transfer.Share
import java.io.File

/** Start page of the folders view: storage volumes and common shortcuts. */
@Composable
fun BrowseHome(vm: MainViewModel) {
    val ctx = LocalContext.current
    val r = Environment.getExternalStorageDirectory().absolutePath
    val shortcuts = listOf(
        "التنزيلات" to "$r/Download", "الكاميرا" to "$r/DCIM/Camera", "الصور" to "$r/Pictures", "لقطات الشاشة" to "$r/Pictures/Screenshots",
        "المستندات" to "$r/Documents", "الموسيقى" to "$r/Music", "الأفلام" to "$r/Movies",
        "واتساب" to "$r/Android/media/com.whatsapp/WhatsApp/Media", "تيليجرام" to "$r/Telegram", "تيليجرام (تنزيلات)" to "$r/Download/Telegram",
        "البلوتوث" to "$r/Download/Bluetooth", "المسترجعة" to "$r/Download/مسترجع",
    ).filter { File(it.second).isDirectory }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { SectionTitle("الذاكرة") }
        items(Storage.roots(ctx).size) { i ->
            val root = Storage.roots(ctx)[i]
            val (free, total) = Storage.freeSpace(root.path)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                .clickable { vm.folder = root.path; vm.highlight = null }.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (i == 0) Icons.Default.PhoneAndroid else Icons.Default.SdStorage, null, tint = MaterialTheme.colorScheme.primary)
                    Text("  " + root.label, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("${Fmt.size(total - free)} من ${Fmt.size(total)}", style = MaterialTheme.typography.bodySmall)
                }
                if (total > 0) LinearProgressIndicator(progress = { (total - free).toFloat() / total }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        item { SectionTitle("اختصارات") }
        items(shortcuts.size) { i ->
            val (l, p) = shortcuts[i]
            FolderRow(l, vm.dirStats[p]) { vm.folder = p; vm.highlight = null }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.size(30.dp)) }
    }
}

@Composable
fun FolderRow(name: String, stats: Pair<Int, Long>?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f)) {
            Ellip(name)
            Text(stats?.let { "${it.first} ملف" } ?: "فارغ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        stats?.let { Text(Fmt.size(it.second), style = MaterialTheme.typography.bodySmall) }
    }
}

/** Clickable path: each part jumps to that folder. */
@Composable
fun Breadcrumb(vm: MainViewModel, dir: String) {
    val ctx = LocalContext.current
    val root = Storage.roots(ctx).map { it.path }.filter { dir.startsWith(it) }.maxByOrNull { it.length } ?: Environment.getExternalStorageDirectory().absolutePath
    val label = Storage.roots(ctx).firstOrNull { it.path == root }?.label ?: "الجوال"
    val parts = dir.removePrefix(root).split('/').filter { it.isNotEmpty() }
    val scroll = rememberScrollState()
    LaunchedEffect(dir) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).horizontalScroll(scroll).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("🏠", Modifier.clickable { vm.folder = null }.padding(horizontal = 6.dp))
        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.clickable { vm.folder = root }.padding(horizontal = 6.dp), fontWeight = if (parts.isEmpty()) FontWeight.Bold else FontWeight.Normal)
        var acc = root
        parts.forEachIndexed { i, p ->
            acc = "$acc/$p"; val target = acc
            Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(p, Modifier.clickable { vm.folder = target }.padding(horizontal = 6.dp), fontWeight = if (i == parts.lastIndex) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

/** Contents of one folder: sub-folders first, then its files. */
@Composable
fun FolderContents(vm: MainViewModel, dir: String?, files: List<FileItem>, onPeek: (Long?) -> Unit) {
    val ctx = LocalContext.current
    val state = rememberLazyListState()
    val dirs = remember(dir, vm.dirStats, vm.sortBy, vm.showHidden, vm.files, vm.query) {
        if (vm.query.isNotBlank() || dir == null) vm.matchFolders(vm.query) else vm.subFolders(dir)
    }
    LaunchedEffect(dir) { state.scrollToItem(0) }
    LaunchedEffect(files, vm.highlight) {
        val h = vm.highlight ?: return@LaunchedEffect
        val i = files.indexOfFirst { it.path == h || it.name == h }
        if (i >= 0) state.scrollToItem(dirs.size + maxOf(0, i - 2))
    }
    if (dir != null && vm.query.isBlank()) androidx.activity.compose.BackHandler {
        val up = dir.substringBeforeLast('/')
        vm.folder = if (Storage.roots(ctx).any { it.path == dir }) null else up
    }
    val total = dirs.size + files.size
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().dragSelect(state, vm.selected, { i -> if (i >= dirs.size) files.getOrNull(i - dirs.size)?.id else null }, onPeek = onPeek) { vm.selected = it }, state = state) {
            items(total, key = { i -> if (i < dirs.size) "d" + dirs[i].absolutePath else "f" + files[i - dirs.size].id }) { i ->
                if (i < dirs.size) {
                    val d = dirs[i]
                    FolderRow(if (vm.query.isNotBlank()) d.absolutePath.substringAfter("/emulated/0") else d.name, vm.dirStats[d.absolutePath]) {
                        vm.query = ""; vm.folder = d.absolutePath; vm.highlight = null
                    }
                } else {
                    val f = files[i - dirs.size]
                    FileRow(f, f.id in vm.selected, vm.selected.isNotEmpty(), onTap = { vm.view(f, files) },
                        onCheck = { vm.selected = if (f.id in vm.selected) vm.selected - f.id else vm.selected + f.id },
                        mark = vm.highlight != null && (f.path == vm.highlight || f.name == vm.highlight))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
            if (total == 0) item { Text("المجلد فارغ", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        FastScroller(state, total, name = { i -> if (i < dirs.size) "📁 " + dirs[i].name else files.getOrNull(i - dirs.size)?.name }) { i -> if (i < dirs.size) dirs[i].name.take(1) else sortLabel(files.getOrNull(i - dirs.size), vm.sortBy) }
    }
}
