package app.lenslift.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lenslift.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// "Golden hour" on ink: the colours of the logo (tools/logo.py).
val Gold = Color(0xFFFFD25E)
val Amber = Color(0xFFFFB547)
val Orange = Color(0xFFFF8A3D)
val Coral = Color(0xFFF2456E)
val Ink = Color(0xFF0E0F1A)
val InkTop = Color(0xFF241650)
val Online = Color(0xFF5BE49B)
val Offline = Color(0xFF8C8AA6)

/** The logo's gradient, for the few things that deserve it (primary actions, progress). */
val BrandGradient = Brush.linearGradient(listOf(Gold, Orange, Coral))
val BrandGradientH = Brush.horizontalGradient(listOf(Amber, Orange, Coral))

private val Colors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF2B1700),
    primaryContainer = Color(0xFF4A2C12),
    onPrimaryContainer = Color(0xFFFFDDB8),
    inversePrimary = Color(0xFF8A5200),
    secondary = Color(0xFFFFB4A1),
    onSecondary = Color(0xFF3D1408),
    secondaryContainer = Color(0xFF3A2C1A),
    onSecondaryContainer = Color(0xFFFFDDB3),
    tertiary = Coral,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF5C1830),
    onTertiaryContainer = Color(0xFFFFD9E1),
    background = Ink,
    onBackground = Color(0xFFECEAF5),
    surface = Ink,
    onSurface = Color(0xFFECEAF5),
    surfaceVariant = Color(0xFF24263A),
    onSurfaceVariant = Color(0xFFA9A8BE),
    surfaceTint = Amber,
    surfaceDim = Ink,
    surfaceBright = Color(0xFF2E3046),
    surfaceContainerLowest = Color(0xFF090A12),
    surfaceContainerLow = Color(0xFF131424),
    surfaceContainer = Color(0xFF181A2C),
    surfaceContainerHigh = Color(0xFF1F2135),
    surfaceContainerHighest = Color(0xFF282A40),
    inverseSurface = Color(0xFFECEAF5),
    inverseOnSurface = Color(0xFF1B1C2A),
    outline = Color(0xFF55576F),
    outlineVariant = Color(0xFF2E3046),
    error = Color(0xFFFF7A7A),
    onError = Color(0xFF3B0A0A),
    errorContainer = Color(0xFF4D1A22),
    onErrorContainer = Color(0xFFFFDAD8),
    scrim = Color.Black,
)

private fun manrope(weight: Int) = Font(
    R.font.manrope, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Manrope = FontFamily(manrope(400), manrope(500), manrope(600), manrope(700), manrope(800))

private val Type = Typography().let { t ->
    fun TextStyle.m(w: Int? = null, track: Float? = null) =
        copy(fontFamily = Manrope, fontWeight = w?.let(::FontWeight) ?: fontWeight, letterSpacing = track?.sp ?: letterSpacing)
    Typography(
        displayLarge = t.displayLarge.m(700, -1.5f),
        displayMedium = t.displayMedium.m(700, -1f),
        displaySmall = t.displaySmall.m(700, -0.5f),
        headlineLarge = t.headlineLarge.m(700, -0.5f),
        headlineMedium = t.headlineMedium.m(700, -0.4f),
        headlineSmall = t.headlineSmall.m(700, -0.3f),
        titleLarge = t.titleLarge.m(700, -0.3f),
        titleMedium = t.titleMedium.m(700, -0.1f),
        titleSmall = t.titleSmall.m(700, 0f),
        bodyLarge = t.bodyLarge.m(500),
        bodyMedium = t.bodyMedium.m(500),
        bodySmall = t.bodySmall.m(500),
        labelLarge = t.labelLarge.m(700, 0.1f),
        labelMedium = t.labelMedium.m(700, 0.2f),
        labelSmall = t.labelSmall.m(700, 0.3f),
    )
}

private val Shape = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun LensliftTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, shapes = Shape, content = content)
}

private val fullDay = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
private val shortDay = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL, FormatStyle.SHORT)
private val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM)
private val stamp = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

fun fmtDay(day: String): String = if (day.isEmpty()) "Undated" else runCatching { LocalDate.parse(day).format(fullDay) }.getOrDefault(day)
fun fmtShortDay(day: String): String = if (day.isEmpty()) "Undated" else runCatching { LocalDate.parse(day).format(shortDay) }.getOrDefault(day)
fun fmtDateTime(ms: Long): String = runCatching { Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateTime) }
    .getOrElse { Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(stamp) }
fun fmtTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(time)
fun fmtStamp(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(stamp)

fun plural(n: Int, one: String, many: String = one + "s") = "%,d %s".format(n, if (n == 1) one else many)
