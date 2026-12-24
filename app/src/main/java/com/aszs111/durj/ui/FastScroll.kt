package com.aszs111.durj.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.KeyboardDoubleArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aszs111.durj.SortBy
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Fmt
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * أدوات التنقل في القوائم الطويلة، توضع داخل الـBox نفسه مع LazyColumn:
 * - شريط تمرير على الحافة اليمنى: اسحبه فتظهر بجانبه أسماء الملفات عند موضعه.
 * - أسهم: أول القائمة، شاشة لأعلى، شاشة لأسفل، آخر القائمة.
 * [label] قيمة الفرز (حرف، حجم، تاريخ…)، و[name] اسم العنصر.
 */
@Composable
fun FastScroller(state: LazyListState, count: Int, name: (Int) -> String? = { null }, label: (Int) -> String? = { null }) {
    if (count < 30) return
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    val frac = if (dragging) dragFrac else state.firstVisibleItemIndex.toFloat() / (count - 1).coerceAtLeast(1)
    val page by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val trackH = maxHeight
        val thumbH = 56.dp
        val y = (trackH - thumbH) * frac.coerceIn(0f, 1f)
        Box(Modifier.align(AbsoluteAlignment.TopRight).width(40.dp).fillMaxHeight()
            .pointerInput(count) {
                fun jump(py: Float) {
                    val f = (py / size.height).coerceIn(0f, 1f); dragFrac = f
                    scope.launch { state.scrollToItem((f * (count - 1)).roundToInt()) }
                }
                detectVerticalDragGestures(
                    onDragStart = { o -> dragging = true; jump(o.y) },
                    onDragEnd = { dragging = false }, onDragCancel = { dragging = false },
                ) { ch, _ -> ch.consume(); jump(ch.position.y) }
            }
            .pointerInput(count) {
                detectTapGestures { o ->
                    val f = (o.y / size.height).coerceIn(0f, 1f)
                    scope.launch { state.scrollToItem((f * (count - 1)).roundToInt()) }
                }
            })
        Box(Modifier.align(AbsoluteAlignment.TopRight).absoluteOffset(y = y).padding(end = 3.dp)
            .width(if (dragging) 12.dp else 7.dp).height(thumbH).clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (dragging) 1f else 0.55f)))

        // أسماء الملفات بجانب الشريط أثناء السحب
        if (dragging) {
            val at = (dragFrac * (count - 1)).roundToInt()
            val names = (at - 2..at + 2).filter { it in 0 until count }.map { it to name(it) }
            val key = label(at)
            if (key != null || names.any { it.second != null }) {
                val boxH = 150.dp
                val top = (y + thumbH / 2 - boxH / 2).coerceIn(0.dp, (trackH - boxH).coerceAtLeast(0.dp))
                Surface(Modifier.align(AbsoluteAlignment.TopRight).absoluteOffset(x = (-26).dp, y = top).widthIn(max = 270.dp),
                    shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primary, shadowElevation = 6.dp) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        key?.let { Text(it, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
                        names.forEach { (i, n) ->
                            if (n != null) Text(n, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (i == at) Color.White else Color.White.copy(alpha = 0.65f),
                                fontWeight = if (i == at) FontWeight.Bold else FontWeight.Normal,
                                style = if (i == at) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // أسهم التنقل: أول القائمة، شاشة لأعلى، شاشة لأسفل، آخر القائمة
        Column(Modifier.align(AbsoluteAlignment.BottomLeft).padding(start = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NavBtn(Icons.Default.KeyboardDoubleArrowUp, "أول القائمة") { scope.launch { state.scrollToItem(0) } }
            NavBtn(Icons.Default.KeyboardArrowUp, "شاشة لأعلى") { scope.launch { state.animateScrollToItem((state.firstVisibleItemIndex - page).coerceAtLeast(0)) } }
            NavBtn(Icons.Default.KeyboardArrowDown, "شاشة لأسفل") { scope.launch { state.animateScrollToItem((state.firstVisibleItemIndex + page).coerceAtMost(count - 1)) } }
            NavBtn(Icons.Default.KeyboardDoubleArrowDown, "آخر القائمة") { scope.launch { state.scrollToItem(count - 1) } }
        }
    }
}

@Composable
private fun NavBtn(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.primary, shadowElevation = 3.dp, modifier = Modifier.size(40.dp)) {
        Box(contentAlignment = androidx.compose.ui.Alignment.Center) { Icon(icon, desc) }
    }
}

/** قيمة الفرز للملف بحسب الفرز الحالي. */
fun sortLabel(f: FileItem?, by: SortBy): String? = f?.let {
    when (by) {
        SortBy.NAME -> it.name.take(1).uppercase()
        SortBy.TYPE -> it.ext.uppercase().ifEmpty { "؟" }
        SortBy.SIZE -> if (it.size > 0) Fmt.size(it.size) else null
        SortBy.DATE -> if (it.date > 0) Fmt.date(it.date) else null
    }
}
