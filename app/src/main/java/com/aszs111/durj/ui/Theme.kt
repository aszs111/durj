package com.aszs111.durj.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aszs111.durj.R

val Markazi = FontFamily(Font(R.font.markazi, FontWeight.Normal), Font(R.font.markazi, FontWeight.Bold))

val Green = Color(0xFF1F6F5C)
val Warn = Color(0xFFB5461F)
val Amber = Color(0xFFC98A17)
val Slate = Color(0xFF5B7F8A)

val CatColors = mapOf(
    "صور" to Color(0xFF2F8F6F), "فيديو" to Color(0xFF7A4FB5), "صوت" to Color(0xFFC0662A), "مستندات" to Color(0xFF2A6FB0),
    "أرشيف" to Color(0xFF8A6D2A), "تطبيقات" to Color(0xFF3D8C3D), "أكواد" to Color(0xFF465A66), "أخرى" to Color(0xFF8A8F90),
)

private fun TextStyle.m(scale: Float = 1.2f) = copy(fontFamily = Markazi, fontSize = fontSize * scale, lineHeight = lineHeight * scale)

@Composable
fun DurjTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(primary = Color(0xFF57B79B), secondaryContainer = Color(0xFF24443B), background = Color(0xFF141A1A), surface = Color(0xFF1C2424))
    else lightColorScheme(primary = Green, secondaryContainer = Color(0xFFD4EBE3), background = Color(0xFFF6F4EF), surface = Color.White, surfaceVariant = Color(0xFFEFEBE3))
    val t = Typography()
    val typo = Typography(
        displaySmall = t.displaySmall.m(), headlineMedium = t.headlineMedium.m(), headlineSmall = t.headlineSmall.m(),
        titleLarge = t.titleLarge.m(), titleMedium = t.titleMedium.m(), titleSmall = t.titleSmall.m(),
        bodyLarge = t.bodyLarge.m(), bodyMedium = t.bodyMedium.m(), bodySmall = t.bodySmall.m(),
        labelLarge = t.labelLarge.m(), labelMedium = t.labelMedium.m(), labelSmall = t.labelSmall.m(),
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = colors, typography = typo, content = content)
    }
}

@Composable
fun CheckCircle(on: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.size(28.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center) {
        if (on) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun TypeBadge(ext: String, cat: String) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(CatColors[cat] ?: Color.Gray), contentAlignment = Alignment.Center) {
        Text(ext.take(4).uppercase().ifEmpty { "؟" }, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
    }
}

@Composable
fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Progress(label: String, value: Float?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        if (value == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator(progress = { value }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun SevTag(sev: Int) {
    val (c, t) = when (sev) { 3 -> Warn to "خطير"; 2 -> Amber to "متوسط"; 1 -> Slate to "ملاحظة"; else -> Green to "سليم" }
    Text(t, color = Color.White, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c).padding(horizontal = 8.dp, vertical = 1.dp))
}

@Composable
fun SectionTitle(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))

@Composable
fun Ellip(t: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = Color.Unspecified, modifier: Modifier = Modifier) =
    Text(t, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
