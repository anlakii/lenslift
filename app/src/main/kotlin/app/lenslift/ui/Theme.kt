package app.lenslift.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The portal's amber accent. */
val Amber = Color(0xFFF5A524)

private val LightColors = lightColorScheme(
    primary = Color(0xFF825500),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDB3),
    onPrimaryContainer = Color(0xFF291800),
    secondary = Color(0xFF6F5B40),
    secondaryContainer = Color(0xFFFADEBC),
    background = Color(0xFFFBF8F3),
    surface = Color(0xFFFBF8F3),
)

private val DarkColors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF452B00),
    primaryContainer = Color(0xFF633F00),
    onPrimaryContainer = Color(0xFFFFDDB3),
    secondary = Color(0xFFDDC2A1),
    secondaryContainer = Color(0xFF56442A),
    background = Color(0xFF151310),
    surface = Color(0xFF151310),
)

@Composable
fun LensliftTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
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
