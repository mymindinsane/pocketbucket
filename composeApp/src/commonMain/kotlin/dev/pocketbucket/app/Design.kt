package dev.pocketbucket.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LightColors = lightColorScheme(
    primary = Color(0xFF0969DA), onPrimary = Color.White, primaryContainer = Color(0xFFDDF0FF),
    onPrimaryContainer = Color(0xFF0558B5), secondary = Color(0xFF52647A),
    background = Color.White, onBackground = Color(0xFF1C232C),
    surface = Color.White, onSurface = Color(0xFF1C232C), onSurfaceVariant = Color(0xFF596573),
    surfaceContainer = Color(0xFFF6F8FA), surfaceContainerHigh = Color(0xFFEAEFF4),
    surfaceContainerLow = Color.White, surfaceVariant = Color(0xFFF6F8FA),
    outline = Color(0xFF84909E), outlineVariant = Color(0xFFD9E0E7),
    error = Color(0xFFBC2531), errorContainer = Color(0xFFFFEBE9), onErrorContainer = Color(0xFF981B26),
)
internal val DarkColors = darkColorScheme(
    primary = Color(0xFF79B8FF), onPrimary = Color(0xFF082442), primaryContainer = Color(0xFF132F4B),
    onPrimaryContainer = Color(0xFF9ECBFF), secondary = Color(0xFFABBED4),
    background = Color(0xFF0D1117), onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF0D1117), onSurface = Color(0xFFE6EDF3), onSurfaceVariant = Color(0xFFA1ACB9),
    surfaceContainer = Color(0xFF161B22), surfaceContainerHigh = Color(0xFF222B35),
    surfaceContainerLow = Color(0xFF161B22), surfaceVariant = Color(0xFF161B22),
    outline = Color(0xFF7D8997), outlineVariant = Color(0xFF303843),
    error = Color(0xFFFF9296), errorContainer = Color(0xFF421920), onErrorContainer = Color(0xFFFFB3BA),
)
internal val ColorScheme.dark get() = surface.luminance() < 0.5f
internal val ColorScheme.green get() = if (dark) Color(0xFF56D364) else Color(0xFF15783A)
internal val ColorScheme.purple get() = if (dark) Color(0xFFC7A4FF) else Color(0xFF7543BA)
internal val ColorScheme.orange get() = if (dark) Color(0xFFFFB365) else Color(0xFFAD5000)
internal val colors: ColorScheme @Composable get() = MaterialTheme.colorScheme
internal val type: Typography @Composable get() = MaterialTheme.typography
internal val ButtonShape = RoundedCornerShape(10.dp)
internal val Hairline = 0.5.dp

@Composable
internal fun DividerLine(start: Int = 0) {
    HorizontalDivider(Modifier.padding(start = start.dp), thickness = Hairline)
}

@Composable
internal fun Avatar(name: String, author: Boolean = false) {
    val initials = name.trim().split(' ').filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.take(1).uppercase() }
    val tint = if (author) colors.purple else colors.primary
    Box(Modifier.size(32.dp).background(tint.copy(alpha = .13f), CircleShape), contentAlignment = Alignment.Center) {
        Text(initials, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// Lightweight, consistent 24-unit line icons shared by both platforms.
internal object Glyph {
    private fun icon(data: String, filled: Boolean = false) =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = addPathNodes(data), stroke = SolidColor(Color.Black), strokeLineWidth = 1.85f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                fill = if (filled) SolidColor(Color.Black) else null).build()

    val Back = icon("M20 12H4 M11 5L4 12L11 19")
    val Next = icon("M9 6L15 12L9 18")
    val Down = icon("M6 9L12 15L18 9")
    val More = icon("M12 5v.9 M12 11.5v.9 M12 18v.9")
    val Refresh = icon("M20 4V10H14 M20 10A8.2 8.2 0 1 0 19.5 15")
    val Close = icon("M6 6L18 18 M18 6L6 18")
    val Folder = icon("M2 7V5.5Q2 4 3.5 4H9L11.5 7H20.5Q22 7 22 8.5V18.5Q22 20 20.5 20H3.5Q2 20 2 18.5Z", true)
    val File = icon("M5 3Q5 2 6 2H14L20 8V21Q20 22 19 22H6Q5 22 5 21Z M14 2V8H20")
    val Repo = icon("M5 19V5Q5 3 7 3H19V21H7Q5 21 5 19Q5 17 7 17H19 M9 7H14 M9 10H12")
    val Code = icon("M7 6L1.5 12L7 18 M17 6L22.5 12L17 18 M14 4L10 20")
    val Diff = icon("M4 3H20Q21 3 21 4V20Q21 21 20 21H4Q3 21 3 20V4Q3 3 4 3Z M9 9H15 M12 6V12 M9 16H15")
    val Commit = icon("M1 12H7 M17 12H23 M7 12a5 5 0 1 0 10 0a5 5 0 1 0 -10 0Z")
    private const val ends = "M3 5.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0Z M3 18.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0Z M5.5 8V16 "
    private const val right = "M16 18.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0Z "
    val Branch = icon(ends + "M16 5.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0Z M18.5 8C18.5 15 7 10 6 16")
    val Pull = icon(ends + right + "M18.5 16V9Q18.5 5.5 15 5.5H12 M15 2.5L12 5.5L15 8.5")
    val Merge = icon(ends + right + "M6 8C7 14 17 10 18 16")
    val Arrow = icon("M3 12H21 M15 6L21 12L15 18")
    val Wrap = icon("M3 5H21 M3 11H17Q21 11 21 15Q21 19 17 19H12 M15 16L12 19L15 22 M3 18H7")
    val Tick = icon("M4 12L9 17L20 6")
    val Review = icon("M3 5Q3 3 5 3H19Q21 3 21 5V15Q21 17 19 17H10L5 21V17Q3 17 3 15Z M8 10L11 13L16 7")
    val Alert = icon("M2.5 12a9.5 9.5 0 1 0 19 0a9.5 9.5 0 1 0 -19 0Z M12 7V13 M12 17V17.3")
    val Pending = icon("M2.5 12a9.5 9.5 0 1 0 19 0a9.5 9.5 0 1 0 -19 0Z M12 6V12L16 14")
    val Change = icon("M4 16L17 3L21 7L8 20L3 21Z M14 6L18 10")
    val Lock = icon("M5 10H19V21H5Z M8 10V7a4 4 0 0 1 8 0V10 M12 15V17")
    val Bucket = icon("M3 8H21L18.5 21H5.5Z M6.5 8C6.5 0 17.5 0 17.5 8 M10 13H14")
}
