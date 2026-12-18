package com.aszs111.durj.watch

import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aszs111.durj.ai.AiPrefs
import com.aszs111.durj.ai.Gemini
import com.aszs111.durj.data.Dups
import com.aszs111.durj.data.Fmt
import com.aszs111.durj.data.Storage
import com.aszs111.durj.data.Trash
import com.aszs111.durj.security.ApkScan
import com.aszs111.durj.security.Finding
import com.aszs111.durj.transfer.Share
import com.aszs111.durj.ui.Act
import com.aszs111.durj.ui.DurjTheme
import com.aszs111.durj.ui.Ellip
import com.aszs111.durj.ui.FindingCard
import com.aszs111.durj.ui.MoveDialog
import com.aszs111.durj.ui.Thumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Floating window shown as soon as a new file arrives, with every action for it. */
class NewFileActivity : ComponentActivity() {
    private var path by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        path = intent.getStringExtra("path") ?: ""
        setContent { DurjTheme { Sheet(path) { finish() } } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        path = intent.getStringExtra("path") ?: path
    }
}

@Composable
private fun Sheet(path: String, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember(path) { mutableStateOf(File(path)) }
    val item = remember(file) { Storage.item(file, 0) }
    var status by remember(path) { mutableStateOf<String?>(null) }
    var findings by remember(path) { mutableStateOf<List<Finding>?>(null) }
    var aiText by remember(path) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var moveDlg by remember { mutableStateOf(false) }
    var renameDlg by remember { mutableStateOf(false) }
    var dupPaths by remember(path) { mutableStateOf<List<String>?>(null) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().clickable(onClick = close))
        Surface(Modifier.fillMaxWidth().heightIn(max = 640.dp), shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding()) {
                Text("ملف جديد", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Thumb(item)
                    Column(Modifier.padding(start = 10.dp).weight(1f)) {
                        Ellip(item.name, style = MaterialTheme.typography.titleMedium)
                        Ellip("${Fmt.size(item.size)} — ${item.cat} — ${item.path.substringBeforeLast('/').substringAfter("/0/")}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.padding(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Act(Icons.AutoMirrored.Filled.OpenInNew, "فتح") { Share.open(ctx, file) }
                    Act(Icons.Default.Share, "مشاركة") { Share.share(ctx, listOf(file)) }
                    Act(Icons.Default.Bluetooth, "بلوتوث") { Share.bluetooth(ctx, listOf(file)) }
                    Act(Icons.Default.DriveFileMove, "نقل") { moveDlg = true }
                    Act(Icons.Default.Edit, "تسمية") { renameDlg = true }
                    Act(Icons.Default.ContentCopy, "مكرر؟") {
                        busy = true
                        scope.launch {
                            dupPaths = withContext(Dispatchers.IO) { findSameContent(ctx, file) }
                            busy = false
                        }
                    }
                    if (item.ext in setOf("apk", "apks", "xapk")) Act(Icons.Default.Security, "فحص أمني") {
                        scope.launch { findings = withContext(Dispatchers.IO) { ApkScan.file(ctx, file.absolutePath) } }
                    }
                    if (item.cat == "صور") {
                        Act(Icons.Default.AutoAwesome, "صِف") { ask(ctx, scope, file, "صف هذه الصورة بالعربية في سطرين.", { busy = it }) { aiText = it } }
                        Act(Icons.Default.TextSnippet, "استخرج النص") { ask(ctx, scope, file, "استخرج كل النص المكتوب في هذه الصورة كما هو، بلا تعليق.", { busy = it }) { aiText = it } }
                    }
                    Act(Icons.Default.Delete, "حذف") {
                        scope.launch { withContext(Dispatchers.IO) { Trash.put(ctx, listOf(file)) }; close() }
                    }
                }
                if (busy) Text("جارٍ…", color = MaterialTheme.colorScheme.primary)
                status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                dupPaths?.let { d ->
                    if (d.isEmpty()) Text("لا توجد نسخة أخرى من هذا الملف على الجوال ✔")
                    else {
                        Text("توجد ${d.size} نسخة مطابقة:", fontWeight = FontWeight.Bold)
                        d.take(5).forEach { Ellip(it.substringAfter("/0/"), style = MaterialTheme.typography.bodySmall) }
                        TextButton({ scope.launch { withContext(Dispatchers.IO) { Trash.put(ctx, listOf(file)) }; close() } }) { Text("احذف هذا الملف الجديد (المكرر)") }
                    }
                }
                aiText?.let { Text(it, Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp)) }
                findings?.forEach { FindingCard(it) }
                TextButton(close, Modifier.align(Alignment.End)) { Text("إغلاق") }
            }
        }
    }

    if (moveDlg) MoveDialog(onDismiss = { moveDlg = false }) { dir, copy ->
        moveDlg = false
        scope.launch {
            val t = Storage.uniqueTarget(File(dir).apply { mkdirs() }, file.name)
            val ok = withContext(Dispatchers.IO) { if (copy) runCatching { file.copyTo(t); true }.getOrDefault(false) else Storage.move(file, t) }
            if (ok) { Storage.rescan(ctx, listOf(file.absolutePath, t.absolutePath)); if (!copy) file = t; status = (if (copy) "نُسخ إلى " else "نُقل إلى ") + dir.substringAfter("/0/") }
        }
    }
    if (renameDlg) {
        var name by remember { mutableStateOf(file.name) }
        AlertDialog(onDismissRequest = { renameDlg = false }, title = { Text("إعادة تسمية") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                Button({
                    val t = File(file.parentFile, name.trim())
                    if (!t.exists() && file.renameTo(t)) { Storage.rescan(ctx, listOf(file.absolutePath, t.absolutePath)); file = t; status = "تمت إعادة التسمية" }
                    renameDlg = false
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton({ renameDlg = false }) { Text("إلغاء") } })
    }
}

private fun ask(ctx: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, f: File, q: String, busy: (Boolean) -> Unit, done: (String) -> Unit) {
    if (AiPrefs.key(ctx).isBlank()) { done("أضف مفتاح Gemini من: الأدوات ← الإعدادات"); return }
    busy(true)
    scope.launch {
        val r = withContext(Dispatchers.IO) { runCatching { Gemini.askImage(ctx, f.absolutePath, q) }.getOrElse { it.message ?: "خطأ" } }
        busy(false); done(r)
    }
}

/** Finds other files with identical content using MediaStore's size index, then SHA-256. */
private fun findSameContent(ctx: android.content.Context, f: File): List<String> {
    val size = f.length()
    val out = mutableListOf<String>()
    val uri = MediaStore.Files.getContentUri("external")
    ctx.contentResolver.query(uri, arrayOf(MediaStore.Files.FileColumns.DATA), "${MediaStore.Files.FileColumns.SIZE}=?", arrayOf(size.toString()), null)?.use { c ->
        while (c.moveToNext()) c.getString(0)?.let { if (it != f.absolutePath) out += it }
    }
    if (out.isEmpty()) {
        // MediaStore may not know every file yet: check the Download folder directly
        File(Environment.getExternalStorageDirectory(), "Download").walkTopDown().maxDepth(3)
            .filter { it.isFile && it.length() == size && it.absolutePath != f.absolutePath }.forEach { out += it.absolutePath }
    }
    if (out.isEmpty()) return out
    val h = Dups.fullHash(f) ?: return emptyList()
    return out.filter { File(it).exists() && Dups.fullHash(File(it)) == h }
}
