package com.aszs111.durj.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Long-press on a row, then slide the finger over other rows to select them all
 * (like Google Photos). The list auto-scrolls when the finger nears the top/bottom edge.
 * idAt(index) maps a LazyColumn item index to a file id (null for headers).
 */
@Composable
fun Modifier.dragSelect(
    state: LazyListState,
    selected: Set<Long>,
    idAt: (Int) -> Long?,
    onPeek: ((Long?) -> Unit)? = null,
    onChange: (Set<Long>) -> Unit,
): Modifier {
    val haptic = LocalHapticFeedback.current
    var scrollSpeed by remember { mutableFloatStateOf(0f) }
    var lastPos by remember { mutableStateOf<Offset?>(null) }
    val sel by androidx.compose.runtime.rememberUpdatedState(selected)
    val session = remember { DragSession() }

    fun indexAt(p: Offset): Int? = state.layoutInfo.visibleItemsInfo.firstOrNull { p.y.toInt() in it.offset..(it.offset + it.size) }?.index

    fun begin() {
        val id = session.anchorId
        session.pending = false
        session.snapshot = sel
        session.target = id !in sel
        onChange(if (session.target) sel + id else sel - id)
    }

    fun update(p: Offset) {
        if (session.pending) return
        val i = indexAt(p) ?: return
        if (session.anchor < 0 || i == session.last) return
        session.last = i
        val lo = minOf(session.anchor, i); val hi = maxOf(session.anchor, i)
        val next = session.snapshot.toMutableSet()
        for (k in lo..hi) idAt(k)?.let { if (session.target) next += it else next -= it }
        onChange(next)
    }

    LaunchedEffect(scrollSpeed) {
        while (isActive && scrollSpeed != 0f) {
            state.scrollBy(scrollSpeed)
            lastPos?.let { session.last = -1; update(it) }
            delay(16)
        }
    }

    return this.pointerInput(Unit) {
        detectDragGesturesAfterLongPress(
            onDragStart = { p ->
                val i = indexAt(p) ?: return@detectDragGesturesAfterLongPress
                val id = idAt(i) ?: return@detectDragGesturesAfterLongPress
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                session.anchor = i; session.last = i; session.anchorId = id; session.start = p
                begin()  // long press selects the file at once (like any file manager)
                lastPos = p
            },
            onDrag = { change, _ ->
                change.consume()
                val p = change.position; lastPos = p
                // moving the finger after a long press turns the peek into drag-selection
                if (session.pending && (p - session.start).getDistance() > 24.dp.toPx()) begin()
                update(p)
                val h = size.height.toFloat(); val edge = 90.dp.toPx()
                scrollSpeed = when {
                    p.y < edge -> -(edge - p.y) / 4f
                    p.y > h - edge -> (p.y - (h - edge)) / 4f
                    else -> 0f
                }
            },
            onDragEnd = { if (session.pending) onPeek?.invoke(session.anchorId); session.anchor = -1; session.pending = false; scrollSpeed = 0f; lastPos = null },
            onDragCancel = { session.anchor = -1; session.pending = false; scrollSpeed = 0f; lastPos = null },
        )
    }
}

private class DragSession {
    var anchor = -1; var last = -1; var target = true; var snapshot: Set<Long> = emptySet()
    var anchorId = 0L; var pending = false; var start = Offset.Zero
}

@Composable
fun Thumb(f: FileItem) {
    if (f.cat == "صور" && f.ext != "svg") {
        val img by produceState<ImageBitmap?>(null, f.path) {
            value = withContext(Dispatchers.IO) {
                try {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.path, o)
                    var s = 1; while (o.outWidth / (s * 2) >= 96) s *= 2
                    BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
                } catch (e: Throwable) { null }
            }
        }
        val b = img
        if (b != null) { Image(b, null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop); return }
    }
    TypeBadge(f.ext, f.cat)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(f: FileItem, isSel: Boolean, selecting: Boolean, onTap: () -> Unit, onCheck: () -> Unit, mark: Boolean = false) {
    Row(
        Modifier.fillMaxWidth()
            .background(when { isSel -> MaterialTheme.colorScheme.secondaryContainer; mark -> androidx.compose.ui.graphics.Color(0x55F2C14E); else -> MaterialTheme.colorScheme.surface })
            .clickable { if (selecting) onCheck() else onTap() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (selecting) CheckCircle(isSel, Modifier.clickable { onCheck() })
        Thumb(f)
        Column(Modifier.weight(1f)) {
            Ellip(f.name)
            Ellip(f.path.substringBeforeLast('/').substringAfter("/emulated/0").ifEmpty { "/" },
                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (f.size > 0) Text(Fmt.size(f.size), style = MaterialTheme.typography.bodySmall)
            if (f.date > 0) Text(Fmt.date(f.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
