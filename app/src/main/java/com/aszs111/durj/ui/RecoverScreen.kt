package com.aszs111.durj.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.aszs111.durj.MainViewModel
import com.aszs111.durj.cloud.Cloud
import com.aszs111.durj.cloud.Src
import com.aszs111.durj.data.Fmt
import com.aszs111.durj.recover.Recover
import com.aszs111.durj.transfer.Share

@Composable
fun RecoverPage(vm: MainViewModel) {
    val ctx = LocalContext.current
    var kind by remember { mutableStateOf("durj") }
    var sel by remember(kind) { mutableStateOf(setOf<Long>()) }
    var pendingSys by remember { mutableStateOf<List<com.aszs111.durj.recover.Lost>>(emptyList()) }
    val sysLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) vm.afterSystemRestore(pendingSys)
    }
    val kinds = listOf("durj" to "سلة دُرج", "system" to "سلة النظام", "hidden" to "المخفية والمصغّرة", "dropbox" to "Dropbox", "drive" to "Google Drive")

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            kinds.forEach { (k, l) -> FilterChip(kind == k, { kind = k }, label = { Text(l) }) }
        }
        val needsCloud = when (kind) { "dropbox" -> !Cloud.connected(ctx, Src.DROPBOX); "drive" -> !Cloud.connected(ctx, Src.DRIVE); else -> false }
        when {
            kind == "durj" -> TrashPage(vm)
            needsCloud -> Text("اربط الحساب أولًا من: الملفات ← ${if (kind == "dropbox") "Dropbox" else "Google Drive"}", Modifier.padding(16.dp))
            kind == "system" && android.os.Build.VERSION.SDK_INT < 30 -> Text("سلة النظام متاحة من أندرويد 11 فأحدث.", Modifier.padding(16.dp))
            else -> LostList(vm, kind, sel, { sel = it }, { pendingSys = it }) { pi -> sysLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build()) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.LostList(vm: MainViewModel, kind: String, sel: Set<Long>, setSel: (Set<Long>) -> Unit,
                                                                     setPending: (List<com.aszs111.durj.recover.Lost>) -> Unit,
                                                                     launchSystem: (android.app.PendingIntent) -> Unit) {
    val ctx = LocalContext.current
    var preview by remember(kind) { mutableStateOf<com.aszs111.durj.recover.Lost?>(null) }
    preview?.let { l ->
        PreviewDialog(l.item, l.note, if (kind == "hidden") "نسخ إلى التنزيلات/مسترجع" else "استرجاع إلى مكانه",
            load = { Recover.previewFile(ctx, kind, l) },
            onRestore = {
                if (kind == "system") { setPending(listOf(l)); Recover.restoreSystemRequest(ctx, listOf(l.ref))?.let(launchSystem) }
                else vm.restoreLost(kind, listOf(l))
            },
            onClose = { preview = null },
            onLocate = locOf(kind, l)?.let { loc -> { vm.go(loc) } },
            locateHint = locOf(kind, l)?.let { (if (it.src != null) it.src.label + ":" else "") + it.folder.substringAfter("/emulated/0").ifEmpty { "/" } } ?: "")
    }
    run {
        LaunchedEffect(kind) { if (vm.lost[kind] == null) vm.loadLost(kind) }
        var sortBy by remember(kind) { mutableStateOf(com.aszs111.durj.SortBy.DATE) }
        var desc by remember(kind) { mutableStateOf(true) }
        val list = remember(vm.lost[kind], sortBy, desc) {
            val l = vm.lost[kind] ?: emptyList()
            val c: Comparator<com.aszs111.durj.recover.Lost> = when (sortBy) {
                com.aszs111.durj.SortBy.NAME -> compareBy { it.item.name.lowercase() }
                com.aszs111.durj.SortBy.TYPE -> compareBy<com.aszs111.durj.recover.Lost> { it.item.ext }.thenBy { it.item.name.lowercase() }
                com.aszs111.durj.SortBy.SIZE -> compareBy { it.item.size }
                com.aszs111.durj.SortBy.DATE -> compareBy { it.item.date }
            }
            if (desc) l.sortedWith(c.reversed()) else l.sortedWith(c)
        }
        Text(when (kind) {
            "system" -> "ما حذفته من المعرض أو تطبيقات أخرى ولا يزال في سلة أندرويد. يعود كل ملف إلى مكانه الأصلي."
            "hidden" -> "ملفات في مجلدات سلة مخفية تتركها تطبيقات المعرض، وصور مصغّرة لصور ربما حُذفت أصولها. تُنسخ إلى التنزيلات/مسترجع."
            "dropbox" -> "الملفات المحذوفة من حسابك في Dropbox (تبقى قابلة للاسترجاع 30 يومًا أو أكثر حسب اشتراكك). تعود إلى مكانها."
            else -> "ما في سلة مهملات Google Drive (30 يومًا). يعود كل ملف إلى مجلده."
        }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp))
        vm.lostBusy?.let { Progress(it, null) }
        if (kind == "dropbox") vm.verifyInfo?.let { Progress(it, null) }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("فرز:")
            com.aszs111.durj.SortBy.entries.forEach { b ->
                FilterChip(sortBy == b, { if (sortBy == b) desc = !desc else { sortBy = b; desc = b == com.aszs111.durj.SortBy.SIZE || b == com.aszs111.durj.SortBy.DATE } },
                    label = { Text(b.label + if (sortBy == b) (if (desc) " ↓" else " ↑") else "") })
            }
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${list.size} ملف", Modifier.weight(1f))
            TextButton({ vm.loadLost(kind) }, enabled = vm.lostBusy == null) { Text("بحث من جديد") }
        }
        if (list.isEmpty() && vm.lostBusy == null) Text("لم يُعثر على ملفات محذوفة هنا.", Modifier.padding(16.dp))
        val state = rememberLazyListState()
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().dragSelect(state, sel, { i -> list.getOrNull(i)?.item?.id }) { setSel(it) }, state = state) {
            items(list.size, key = { i -> list[i].item.id }) { i ->
                val l = list[i]; val id = l.item.id
                Column {
                    FileRow(l.item, id in sel, sel.isNotEmpty(), onTap = { preview = l },
                        onCheck = { setSel(if (id in sel) sel - id else sel + id) })
                    if (l.note.isNotBlank()) Text(l.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 64.dp, bottom = 4.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
        FastScroller(state, list.size, name = { i -> list.getOrNull(i)?.item?.name }) { i -> sortLabel(list.getOrNull(i)?.item, sortBy) }
        }
        if (sel.isNotEmpty()) {
            val chosen = list.filter { it.item.id in sel }
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({
                    if (kind == "system") {
                        setPending(chosen); Recover.restoreSystemRequest(ctx, chosen.map { it.ref })?.let(launchSystem)
                    } else vm.restoreLost(kind, chosen)
                    setSel(emptySet())
                }, enabled = vm.lostBusy == null) { Text("استرجاع ${chosen.size} ملف") }
                TextButton({ setSel(list.map { it.item.id }.toSet()) }) { Text("تحديد الكل") }
                if (chosen.any { it.item.size > 0 }) Text(Fmt.size(chosen.sumOf { it.item.size }), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}


/** Where a recoverable file is right now (local folder, or its folder in Dropbox). Drive trash has no folder until restored. */
private fun locOf(kind: String, l: com.aszs111.durj.recover.Lost): com.aszs111.durj.Loc? = when (kind) {
    "system", "hidden" -> com.aszs111.durj.Loc(null, l.item.path.substringBeforeLast('/'), l.item.path)
    "dropbox" -> com.aszs111.durj.Loc(com.aszs111.durj.cloud.Src.DROPBOX, l.item.path.substringBeforeLast('/'), l.item.path)
    else -> null
}
