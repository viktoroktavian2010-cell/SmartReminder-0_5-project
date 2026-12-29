package ua.smartreminder

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.*

val Gold = Color(0xFFC9A966)

@Composable fun weekendColor() = if (MaterialTheme.colorScheme.background.red < .2f) Gold else Color(0xFF4F3500)

val ObsidianColors = darkColorScheme(error = Color(0xFFFF5A5F), primary = Gold, onPrimary = Color.Black, background = Color(0xFF050608),
  surface = Color(0xFF14161B), onSurface = Color(0xFFF2F2F4), onSurfaceVariant = Color(0xFFA9ABB3))
val PearlColors = lightColorScheme(primary = Color(0xFF2E2000), error = Color(0xFF7A0014), onPrimary = Color.White, background = Color(0xFF85888E),
  surface = Color(0xFFA6A9AF), onSurface = Color(0xFF000000), onSurfaceVariant = Color(0xFF111215))

@Composable fun appBackground(): Brush {
  val bg = MaterialTheme.colorScheme.background
  val dark = bg.red < .5f
  return Brush.linearGradient(listOf(if (dark) Color(0xFF15120A) else Color(0xFF94979D), bg, if (dark) Color(0xFF0B0C10) else bg))
}

// Выпуклая стеклянная поверхность: тень снизу, блик сверху, объёмная кромка
@Composable fun Modifier.glass(on: Boolean = false, r: Dp = 20.dp): Modifier {
  val s = RoundedCornerShape(r)
  val base = MaterialTheme.colorScheme.surface
  return shadow(if (on) 10.dp else 6.dp, s)
    .background(if (on) Gold.copy(alpha = .22f).compositeOver(base) else base, s)
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .10f), Color.Transparent, Color.Black.copy(alpha = .18f))), s)
    .border(if (on) 2.dp else 1.dp, Brush.verticalGradient(listOf(Color(0xFFEBD9A8), Gold, Color(0xFF6E5A2E))), s)
    .clip(s)
}

// Линейные значки в поле 24x24
const val SUN = "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 2v3M12 19v3M2 12h3M19 12h3M5 5l2 2M17 17l2 2M19 5l-2 2M7 17l-2 2"
const val MOON = "M20 14A8 8 0 0 1 10 4a8 8 0 1 0 10 10"
const val GEAR = "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M18.4 5.6l-2.1 2.1M7.7 16.3l-2.1 2.1"
const val CAL = "M4 6h16v14H4zM4 10h16M8 3v5M16 3v5"
const val HOME = "M4 11l8-7 8 7M6 10v10h12V10"
val categoryIcons = listOf(
  "M5 4h4l2 5-3 2a11 11 0 0 0 5 5l2-3 5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2",
  "M3 4h3l2 11h10l2-8H7M9 19h.1M17 19h.1",
  "M9 5a3 3 0 1 0 0 6a3 3 0 1 0 0-6M3 20a6 6 0 0 1 12 0M16 6a3 3 0 0 1 0 5M18 14a6 6 0 0 1 3 6",
  "M3 7h18v12H3zM3 7l13-3v3M16 13h2",
  HOME,
  "M5 5h5v5H5zM14 5h5v5h-5zM5 14h5v5H5zM14 14h5v5h-5z")

@Composable fun LineIcon(path: String, size: Dp = 24.dp, color: Color = MaterialTheme.colorScheme.primary) {
  val p = remember(path) { PathParser().parsePathString(path).toPath() }
  Canvas(Modifier.size(size)) {
    val k = this.size.minDimension / 24f
    scale(k, k, Offset.Zero) { drawPath(p, color, style = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
  }
}

@Composable fun RoundButton(path: String, click: () -> Unit) =
  Box(Modifier.size(48.dp).glass(r = 24.dp).clickable(onClick = click), Alignment.Center) { LineIcon(path) }
