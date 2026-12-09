// SPDX-License-Identifier: Apache-2.0
package com.readabook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Palette {
    val Ink = Color(0xFF2E4E46)
    val InkSoft = Color(0xFF3F6B5F)
    val Terracotta = Color(0xFFA8563F)
    val Brass = Color(0xFFB08A4A)
    val Paper = Color(0xFFF6F2E9)
    val PaperDeep = Color(0xFFEDE6D8)
    val SurfaceWarm = Color(0xFFFDFBF6)
    val Line = Color(0xFFE2DACA)
    val TextMain = Color(0xFF232323)
    val TextMuted = Color(0xFF6E6A61)
    val NightBg = Color(0xFF14161A)
    val NightSurface = Color(0xFF1B1E23)
    val NightLine = Color(0xFF2A2E35)
    val NightText = Color(0xFFC9C6BE)
    val NightMuted = Color(0xFF85837C)
}

@Composable
fun AppTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(
        primary = Color(0xFF9FD3C2),
        onPrimary = Color(0xFF10231D),
        secondary = Color(0xFFD7B98A),
        background = Palette.NightBg,
        onBackground = Palette.NightText,
        surface = Palette.NightSurface,
        onSurface = Palette.NightText,
        surfaceVariant = Color(0xFF23272E),
        onSurfaceVariant = Palette.NightMuted,
        outline = Palette.NightLine,
        outlineVariant = Palette.NightLine,
        surfaceTint = Color.Transparent
    ) else lightColorScheme(
        primary = Palette.Ink,
        onPrimary = Color.White,
        secondary = Palette.Terracotta,
        background = Palette.Paper,
        onBackground = Palette.TextMain,
        surface = Palette.SurfaceWarm,
        onSurface = Palette.TextMain,
        surfaceVariant = Palette.PaperDeep,
        onSurfaceVariant = Palette.TextMuted,
        outline = Palette.Line,
        outlineVariant = Palette.Line,
        surfaceTint = Color.Transparent
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = Typography(
            displaySmall = TextStyle(fontFamily = FontFamily.Serif, fontSize = 34.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold),
            headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
            titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
            titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
            bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 25.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
            labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
            labelSmall = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp)
        ),
        content = content
    )
}

/** 统一的卡片容器：细边 + 极浅阴影，避免 Material 默认的重投影。 */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(14.dp)),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f),
        modifier = modifier
    )
}

@Composable
fun HealthPill(health: String) {
    val (label, color) = when (health) {
        "ok" -> "正常" to Color(0xFF3D7A5E)
        "fail" -> "失效" to Color(0xFFA8563F)
        else -> "未检测" to Color(0xFF8A8578)
    }
    Box(
        Modifier.clip(RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** 无封面时的兜底：按书名生成稳定的双色书脊。 */
@Composable
fun CoverFallback(title: String, modifier: Modifier = Modifier) {
    val seeds = listOf(
        Palette.Ink to Palette.InkSoft,
        Palette.Terracotta to Color(0xFFC97D5F),
        Color(0xFF4B5D8A) to Color(0xFF7A8CB8),
        Palette.Brass to Color(0xFFD3B077),
        Color(0xFF5B4B6E) to Color(0xFF8A76A0)
    )
    val pair = seeds[(title.hashCode() and 0x7FFFFFFF) % seeds.size]
    Box(
        modifier.background(Brush.linearGradient(listOf(pair.first, pair.second))),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title.take(6),
                color = Color.White,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
            Spacer(Modifier.height(10.dp))
            Box(Modifier.width(22.dp).height(1.dp).background(Color.White.copy(alpha = 0.65f)))
        }
    }
}

@Composable
fun EmptyHint(title: String, detail: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f))
        Spacer(Modifier.height(6.dp))
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f))
    }
}
