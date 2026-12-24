package com.aszs111.durj.ui

import android.graphics.Bitmap
import androidx.compose.material.icons.automirrored.filled.MenuBook
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Fmt
import com.aszs111.durj.data.Storage
import com.aszs111.durj.transfer.Share
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val TEXT = setOf("txt", "md", "csv", "json", "xml", "html", "htm", "kt", "kts", "java", "js", "ts", "py", "css", "gradle", "yml", "yaml", "log", "properties", "sh", "srt")
private val AV = setOf("mp4", "mkv", "mov", "3gp", "m4v", "webm", "mp3", "m4a", "wav", "aac", "ogg", "opus", "flac", "amr")

/**
 * Full-screen viewer inside Durj. [load] returns a readable local file (it may download first).
 * [restoreLabel] / [onRestore] put the action button under the preview.
 */
@Composable
fun PreviewDialog(item: FileItem, note: String, restoreLabel: String?, load: suspend () -> File, onRestore: () -> Unit, onClose: () -> Unit,
                  onLocate: (() -> Unit)? = null, locateHint: String = "", onExternal: (() -> Unit)? = null) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DurjTheme {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(14.dp)) {
                        Ellip(item.name, style = MaterialTheme.typography.titleMedium)
                        Text(listOfNotNull(if (item.size > 0) Fmt.size(item.size) else null, if (item.date > 0) Fmt.date(item.date) else null, note.ifBlank { null })
                            .joinToString(" — "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val result by produceState<Result<File>?>(null, item.path) {
                        value = withContext(Dispatchers.IO) { runCatching { load() } }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF111111)), contentAlignment = Alignment.Center) {
                        val r = result
                        when {
                            r == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(); Spacer(Modifier.height(8.dp)); Text("جارٍ التحضير للعرض…", color = Color.White)
                            }
                            r.isFailure -> Text("تعذر فتح الملف: ${r.exceptionOrNull()?.message ?: ""}", color = Color.White, modifier = Modifier.padding(20.dp))
                            else -> Viewer(r.getOrThrow(), item)
                        }
                    }
                    if (onLocate != null) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton({ onClose(); onLocate() }) { Text("📁 اذهب إلى موقعه") }
                        Spacer(Modifier.padding(4.dp))
                        Ellip(locateHint, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (restoreLabel != null) Button({ onRestore(); onClose() }, Modifier.weight(1f)) { Text(restoreLabel) }
                        else Spacer(Modifier.weight(1f))
                        if (onExternal != null) OutlinedButton(onExternal) { Text("فتح بتطبيق آخر") }
                        OutlinedButton(onClose) { Text("إغلاق") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Viewer(f: File, item: FileItem, active: Boolean = true) {
    val ext = item.ext.ifEmpty { com.aszs111.durj.recover.Recover.sniff(f) ?: "" }
    when {
        Storage.extOf(f.name) == "pdf" || ext == "pdf" -> PdfView(f)
        ImgExt.isImage(ext) -> ImageView(f)
        ext in AV -> if (active) AvView(f, ext) else Text("▶", color = Color.White, fontSize = 64.sp)
        ext in TEXT -> TextView(f, ext)
        else -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
            Text("لا يمكن عرض هذا النوع (${ext.ifEmpty { "غير معروف" }}) داخل دُرج.", color = Color.White)
            Spacer(Modifier.height(10.dp))
            val ctx = LocalContext.current
            OutlinedButton({ Share.open(ctx, f) }) { Text("فتح بتطبيق آخر", color = Color.White) }
        }
    }
}

private object ImgExt { fun isImage(e: String) = e in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ImageView(f: File) {
    val bmp by produceState<Bitmap?>(null, f) {
        value = withContext(Dispatchers.IO) {
            try {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, o)
                var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 2400) s *= 2
                BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
            } catch (e: Throwable) { null }
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val st = rememberTransformableState { z, pan, _ -> scale = (scale * z).coerceIn(1f, 8f); offset = if (scale == 1f) Offset.Zero else offset + pan }
    val b = bmp
    if (b == null) Text("تعذر عرض الصورة (قد تكون تالفة)", color = Color.White)
    else Image(b.asImageBitmap(), null, contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize().transformable(st, canPan = { scale > 1f }).graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y))
}

@Composable
private fun AvView(f: File, ext: String) {
    val audio = ext in setOf("mp3", "m4a", "wav", "aac", "ogg", "opus", "flac", "amr")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (audio) Text("🎧 ملف صوتي — استعمل أزرار التشغيل", color = Color.White, modifier = Modifier.padding(10.dp))
        AndroidView(factory = { c ->
            VideoView(c).apply {
                setVideoPath(f.absolutePath)
                val mc = MediaController(c); mc.setAnchorView(this); setMediaController(mc)
                setOnPreparedListener { start(); mc.show(0) }
            }
        }, modifier = if (audio) Modifier.fillMaxWidth().height(120.dp) else Modifier.fillMaxSize(),
            onRelease = { it.stopPlayback() })
    }
}

@Composable
private fun TextView(f: File, ext: String) {
    val txt by produceState("", f) { value = withContext(Dispatchers.IO) { runCatching { f.inputStream().use { String(it.readNBytesCompat(300_000)) } }.getOrDefault("") } }
    val code = ext !in setOf("txt", "md", "srt")
    SelectionContainer {
        Text(txt, color = Color.White, fontFamily = if (code) FontFamily.Monospace else null, fontSize = if (code) 12.sp else 18.sp,
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp))
    }
}

private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
    val buf = ByteArray(n); var r = 0
    while (r < n) { val k = read(buf, r, n - r); if (k <= 0) break; r += k }
    return buf.copyOf(r)
}

@Composable
private fun PdfView(f: File) {
    val renderer = remember(f) { runCatching { PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)) }.getOrNull() }
    DisposableEffect(renderer) { onDispose { runCatching { renderer?.close() } } }
    if (renderer == null) { Text("تعذر فتح ملف PDF (قد يكون محميًا بكلمة مرور أو تالفًا)", color = Color.White, modifier = Modifier.padding(20.dp)); return }
    val lock = remember { Any() }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(renderer.pageCount) { i ->
            val page by produceState<Bitmap?>(null, i) {
                value = withContext(Dispatchers.IO) {
                    synchronized(lock) {
                        runCatching {
                            renderer.openPage(i).use { p ->
                                val w = 1200; val h = (w.toFloat() * p.height / p.width).toInt()
                                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                                    b.eraseColor(android.graphics.Color.WHITE)
                                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                        }.getOrNull()
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                page?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth) }
                    ?: Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                Text("صفحة ${i + 1} من ${renderer.pageCount}", color = Color.LightGray, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}


/** Large thumbnail for the long-press card: image, video frame, PDF first page or audio cover. */
fun bigThumb(f: File, ext: String): Bitmap? = try {
    when {
        ImgExt.isImage(ext) -> {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, o)
            var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 900) s *= 2
            BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
        }
        ext in AV -> {
            val r = android.media.MediaMetadataRetriever()
            r.setDataSource(f.absolutePath)
            val pic = r.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            val frame = pic ?: r.getFrameAtTime(1_000_000)
            r.release(); frame
        }
        ext == "pdf" -> PdfRenderer(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)).use { pr ->
            pr.openPage(0).use { p ->
                val w = 900; val h = (w.toFloat() * p.height / p.width).toInt()
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            }
        }
        else -> null
    }
} catch (e: Throwable) { null }

/** Card shown on a long press (without moving the finger). */
@Composable
fun PeekCard(item: FileItem, selected: Boolean, onOpen: () -> Unit, onSelect: () -> Unit, onShare: () -> Unit, onTrash: () -> Unit, onDismiss: () -> Unit, onRead: (() -> Unit)? = null) {
    Dialog(onDismissRequest = onDismiss) {
        DurjTheme {
            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(14.dp)) {
                    val bmp by produceState<Bitmap?>(null, item.path) { value = withContext(Dispatchers.IO) { bigThumb(item.file, item.ext) } }
                    Box(Modifier.fillMaxWidth().height(320.dp).background(Color(0xFF111111), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpen), contentAlignment = Alignment.Center) {
                        val b = bmp
                        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        else TypeBadge(item.ext, item.cat)
                        if (item.ext in AV && item.cat == "فيديو") Text("▶", color = Color.White, fontSize = 48.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Ellip(item.name, style = MaterialTheme.typography.titleMedium)
                    Text("${Fmt.size(item.size)} — ${Fmt.date(item.date)}", style = MaterialTheme.typography.bodySmall)
                    Ellip(item.path.substringBeforeLast('/').substringAfter("/0/"), style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Act(androidx.compose.material.icons.Icons.Default.Visibility, "عرض") { onOpen() }
                        Act(androidx.compose.material.icons.Icons.Default.CheckCircle, if (selected) "إلغاء التحديد" else "تحديد") { onSelect(); onDismiss() }
                        if (onRead != null && item.ext.lowercase() in com.aszs111.durj.transfer.Share.BOOK) Act(androidx.compose.material.icons.Icons.AutoMirrored.Filled.MenuBook, "مقروءات") { onRead(); onDismiss() }
                        Act(androidx.compose.material.icons.Icons.Default.Share, "مشاركة") { onShare(); onDismiss() }
                        Act(androidx.compose.material.icons.Icons.Default.Delete, "للسلة") { onTrash(); onDismiss() }
                    }
                }
            }
        }
    }
}


/**
 * Full-screen viewer that swipes through a list (swipe right for the next file, in Arabic order)
 * with an automatic slideshow.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SwipeViewer(items: List<FileItem>, start: Int, onClose: () -> Unit, onLocate: (FileItem) -> Unit, onExternal: (FileItem) -> Unit) {
    if (items.isEmpty()) { onClose(); return }
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = start.coerceIn(0, items.lastIndex)) { items.size }
    var playing by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf(3) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(playing, pager.currentPage, seconds) {
        if (!playing) return@LaunchedEffect
        kotlinx.coroutines.delay(seconds * 1000L)
        if (pager.currentPage < items.lastIndex) pager.animateScrollToPage(pager.currentPage + 1) else playing = false
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DurjTheme {
            Surface(Modifier.fillMaxSize(), color = Color(0xFF111111)) {
                Column(Modifier.fillMaxSize()) {
                    val cur = items[pager.currentPage]
                    Column(Modifier.background(MaterialTheme.colorScheme.background).fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Ellip(cur.name, style = MaterialTheme.typography.titleMedium)
                        Text("${pager.currentPage + 1} من ${items.size} — ${Fmt.size(cur.size)} — ${Fmt.date(cur.date)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1,
                        key = { items[it].id }) { page ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Viewer(items[page].file, items[page], active = page == pager.currentPage && !pager.isScrollInProgress)
                        }
                    }
                    Column(Modifier.background(MaterialTheme.colorScheme.background).fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            Button({ playing = !playing }) { Text(if (playing) "⏸ إيقاف" else "▶ عرض تلقائي") }
                            listOf(2, 3, 5).forEach { sec ->
                                androidx.compose.material3.FilterChip(seconds == sec, { seconds = sec }, label = { Text("$sec ث") })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            OutlinedButton({ onClose(); onLocate(cur) }) { Text("📁 موقعه") }
                            OutlinedButton({ onExternal(cur) }) { Text("فتح بتطبيق آخر") }
                            OutlinedButton({ scope.launch { pager.scrollToPage(0) } }) { Text("⏮ الأولى") }
                            OutlinedButton(onClose) { Text("إغلاق") }
                        }
                    }
                }
            }
        }
    }
}
