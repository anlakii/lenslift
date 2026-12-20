package app.lenslift.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lenslift.JoinPhase
import app.lenslift.R
import app.lenslift.SavedCamera
import app.lenslift.WifiJoin
import app.lenslift.core.CamPhase
import app.lenslift.core.CamState

/** The aperture-and-arrow mark (tools/logo.py). */
@Composable
fun LogoMark(size: Dp, modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.ic_logo_mark), contentDescription = null, modifier = modifier.size(size))
}

/** A soft amber glow behind the mark, like light through a lens. */
private fun Modifier.glow(color: Color = Orange, strength: Float = 0.35f) = drawBehind {
    drawCircle(
        Brush.radialGradient(listOf(color.copy(alpha = strength), color.copy(alpha = strength * 0.25f), Color.Transparent), center, size.minDimension * 0.75f),
        radius = size.minDimension * 0.75f,
    )
}

/** A dot that breathes while something is in progress. */
@Composable
fun StatusDot(color: Color, pulsing: Boolean, modifier: Modifier = Modifier) {
    val a = if (pulsing) {
        val t = rememberInfiniteTransition(label = "dot")
        val v by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot")
        v
    } else 1f
    Box(modifier.size(8.dp).alpha(a).clip(CircleShape).background(color))
}

/** "α6600 · 22 photos" with a live dot, under the wordmark. */
@Composable
fun StatusLine(cam: CamState, join: WifiJoin) {
    val (color, pulsing, label) = when {
        cam.phase == CamPhase.CONNECTED -> Triple(Online, false, buildString {
            append(SavedCamera("", "", cam.model).label.ifEmpty { "Camera" }).append(" · ").append(plural(cam.listed, "photo"))
            if (cam.thumbsPending > 0) append(" · loading ${cam.thumbsPending}")
        })
        cam.phase == CamPhase.SCANNING -> Triple(Amber, true, "Reading the camera… ${cam.scanned}")
        cam.phase == CamPhase.CONNECTING -> Triple(Amber, true, "Connecting…")
        join.phase == JoinPhase.JOINING -> Triple(Amber, true, "Joining ${join.ssid.removePrefix("DIRECT-")}…")
        join.phase == JoinPhase.JOINED -> Triple(Amber, true, "Looking for the camera…")
        else -> Triple(Offline, false, "Camera offline")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(color, pulsing)
        Spacer(Modifier.size(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The primary action: a pill filled with the logo's gradient. */
@Composable
fun BrandButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    compact: Boolean = false,
) {
    val shape = CircleShape
    Row(
        modifier
            .shadow(if (compact) 4.dp else 10.dp, shape, ambientColor = Orange, spotColor = Orange)
            .clip(shape)
            .background(BrandGradientH)
            .clickable(onClick = onClick)
            .heightIn(min = if (compact) 40.dp else 52.dp)
            .padding(horizontal = if (compact) 16.dp else 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Color(0xFF2B1700), modifier = Modifier.size(if (compact) 18.dp else 20.dp))
            Spacer(Modifier.size(8.dp))
        }
        Text(text, style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall, color = Color(0xFF2B1700), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A view tab: gradient when selected, quiet otherwise. */
@Composable
fun PillTab(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    Row(
        Modifier
            .height(36.dp)
            .clip(shape)
            .then(
                if (selected) Modifier.background(BrandGradientH)
                else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (selected) Color(0xFF2B1700) else MaterialTheme.colorScheme.onSurface
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg)
        Spacer(Modifier.size(6.dp))
        Text("%,d".format(count), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = fg.copy(alpha = 0.6f))
    }
}

/** What joining is doing right now, or null when idle. */
@Composable
private fun joinProgress(join: WifiJoin, cam: CamState, localAllowed: Boolean): String? = when {
    join.phase == JoinPhase.JOINING -> "Joining ${join.ssid}…"
    join.phase == JoinPhase.JOINED && !localAllowed -> "Joined. Allow local network access so Lenslift can reach the camera."
    join.phase == JoinPhase.JOINED && cam.phase == CamPhase.CONNECTING -> "Joined. Connecting to the camera…"
    join.phase == JoinPhase.JOINED && !cam.online ->
        "Joined. Looking for the camera…" + if (cam.unreachable.isNotEmpty()) "\n${cam.unreachable}" else ""
    else -> null
}

@Composable
private fun JoinFailed(join: WifiJoin) {
    if (join.phase != JoinPhase.FAILED) return
    Text(join.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/**
 * First run, or an empty library with the camera away: the logo, one line on what
 * Lenslift does, and the ways to connect, best first.
 */
@Composable
fun WelcomeScreen(
    saved: List<SavedCamera>,
    join: WifiJoin,
    cam: CamState,
    localAllowed: Boolean,
    actions: UiActions,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(180.dp).glow(), contentAlignment = Alignment.Center) { LogoMark(112.dp) }
        Text("Lenslift", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Photos from your Sony camera, straight to your phone. No cable, no cloud.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        Spacer(Modifier.height(32.dp))

        val busy = joinProgress(join, cam, localAllowed)
        AnimatedContent(busy, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "connect") { progress ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.widthIn(max = 360.dp)) {
                if (progress != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(progress, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!localAllowed && join.phase == JoinPhase.JOINED) BrandButton("Allow local network access", actions.allowLocalNetwork, Modifier.fillMaxWidth())
                    TextButton(onClick = actions.leaveWifi) { Text("Cancel") }
                } else {
                    saved.firstOrNull()?.let { c ->
                        BrandButton("Quick connect · ${c.label}", { actions.quickConnect(c) }, Modifier.fillMaxWidth(), icon = Icons.Filled.Bolt)
                    }
                    if (saved.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            saved.drop(1).take(3).forEach { c ->
                                FilledTonalButton(onClick = { actions.quickConnect(c) }) { Text(c.label, maxLines = 1) }
                            }
                        }
                    }
                    if (saved.isEmpty()) {
                        BrandButton("Scan the camera's QR code", actions.scanQr, Modifier.fillMaxWidth(), icon = Icons.Filled.QrCodeScanner)
                    } else {
                        FilledTonalButton(onClick = actions.scanQr, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Scan a QR code")
                        }
                    }
                    TextButton(onClick = actions.connect) { Text("Enter Wi-Fi details") }
                    JoinFailed(join)
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        Steps()
    }
}

@Composable
private fun Steps() {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("On the camera", style = MaterialTheme.typography.titleSmall)
            Step(1, "MENU → Network → Send to Smartphone Func. → Send to Smartphone")
            Step(2, "Choose Select on Smartphone to browse everything here, or Select on This Device to share a few")
            Step(3, "Scan the QR code it shows. Next time, one tap reconnects")
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Text("$n", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Above a library while the camera is away: one line of status and the fastest way back. */
@Composable
fun ConnectCard(
    saved: List<SavedCamera>,
    join: WifiJoin,
    cam: CamState,
    localAllowed: Boolean,
    actions: UiActions,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val busy = joinProgress(join, cam, localAllowed)
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 5.dp).size(16.dp), contentAlignment = Alignment.Center) {
                    if (busy != null) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else StatusDot(Offline, false)
                }
                Spacer(Modifier.size(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (busy != null) "Connecting" else "Camera offline", style = MaterialTheme.typography.titleSmall)
                    Text(
                        busy ?: "Everything you saved is here. Queued saves resume when the camera is back.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    JoinFailed(join)
                }
                if (busy != null) IconButton(onClick = actions.leaveWifi) { Icon(Icons.Filled.Close, "Cancel") }
            }
            if (busy == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val c = saved.firstOrNull()
                    Box(Modifier.weight(1f)) {
                        if (c != null) {
                            BrandButton("Quick connect · ${c.label}", { actions.quickConnect(c) }, icon = Icons.Filled.Bolt, compact = true)
                        } else {
                            BrandButton("Scan QR code", actions.scanQr, icon = Icons.Filled.QrCodeScanner, compact = true)
                        }
                    }
                    if (c != null) FilledTonalIconButton(onClick = actions.scanQr) { Icon(Icons.Filled.QrCodeScanner, "Scan QR code") }
                    FilledTonalIconButton(onClick = actions.connect) { Icon(if (c != null) Icons.Filled.Edit else Icons.Filled.Wifi, "Enter Wi-Fi details") }
                }
            } else if (!localAllowed && join.phase == JoinPhase.JOINED) {
                BrandButton("Allow local network access", actions.allowLocalNetwork, compact = true)
            }
        }
    }
}

/** A gradient progress bar, for transfers. */
@Composable
fun BrandProgress(fraction: Float?, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    if (fraction == null) {
        val t = rememberInfiniteTransition(label = "progress")
        val x by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100)), label = "progress")
        Box(
            modifier.height(height).clip(CircleShape).background(track).drawBehind {
                val w = size.width * 0.35f
                val start = (size.width + w) * x - w
                drawRect(BrandGradientH, topLeft = Offset(start, 0f), size = androidx.compose.ui.geometry.Size(w, size.height))
            },
        )
    } else {
        Box(
            modifier.height(height).clip(CircleShape).background(track).drawBehind {
                drawRect(BrandGradientH, size = androidx.compose.ui.geometry.Size(size.width * fraction.coerceIn(0f, 1f), size.height))
            },
        )
    }
}
