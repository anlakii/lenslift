package app.lenslift.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lenslift.core.Exif
import app.lenslift.core.Job
import app.lenslift.core.JobState
import app.lenslift.core.Photo
import app.lenslift.core.fmtNum
import app.lenslift.core.humanBytes
import app.lenslift.lenslift
import coil3.compose.AsyncImage
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(vm: AppViewModel, actions: UiActions, keys: List<String>, start: Int, onClose: () -> Unit) {
    val photos by vm.photos.collectAsStateWithLifecycle()
    val cam by vm.camera.collectAsStateWithLifecycle()
    val activeJobs by vm.activeJobs.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = start) { keys.size }
    var chrome by rememberSaveable { mutableStateOf(true) }
    var info by rememberSaveable { mutableStateOf(false) }
    val current = photos[keys.getOrNull(pager.currentPage)]

    LaunchedEffect(pager.settledPage) { keys.getOrNull(pager.settledPage)?.let(vm::requestDetails) }

    Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            HorizontalPager(state = pager, key = { keys[it] }, modifier = Modifier.fillMaxSize()) { page ->
                val p = photos[keys[page]]
                if (p != null) Page(vm, p, isCurrent = page == pager.settledPage, online = cam.online, onTap = { chrome = !chrome }, onPlay = { actions.open(p) })
            }

            AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
                        .statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close", tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(current?.displayName ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text("${pager.currentPage + 1} / ${keys.size}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
                    }
                    if (current != null) {
                        IconButton(onClick = { vm.setFavorite(listOf(current.key), !current.favorite) }) {
                            Icon(if (current.favorite) Icons.Filled.Star else Icons.Filled.StarBorder, "Favorite", tint = if (current.favorite) Amber else Color.White)
                        }
                        if (current.isSaved) IconButton(onClick = { actions.share(listOf(current)) }) { Icon(Icons.Filled.Share, "Share", tint = Color.White) }
                        IconButton(onClick = { info = true }) { Icon(Icons.Filled.Info, "Details", tint = Color.White) }
                    }
                }
            }

            if (current != null) {
                AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                    BottomActions(vm, current, activeJobs[current.key], cam.online)
                }
            }
        }
    }

    if (info && current != null) {
        ModalBottomSheet(onDismissRequest = { info = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)) {
            InfoPanel(vm, actions, current, activeJobs[current.key], cam.online, onClose = { info = false })
        }
    }
}

@Composable
private fun BottomActions(vm: AppViewModel, p: Photo, job: Job?, online: Boolean) {
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
            .navigationBarsPadding().padding(16.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        when {
            job != null -> {
                val pct = if (job.total > 0) (job.bytes * 100 / job.total).toInt() else 0
                Text(if (job.state == JobState.QUEUED) "Queued for saving" else "Saving… $pct%", color = Color.White)
            }
            p.isSaved -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PhoneAndroid, null, tint = Color(0xFF7EE787), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Saved on this phone", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
            }
            p.onCamera -> Button(onClick = { vm.save(listOf(p.key)) }) {
                Icon(Icons.Filled.Download, null)
                Spacer(Modifier.width(8.dp))
                Text(if (online) "Save original" else "Save when the camera connects")
            }
        }
    }
}

@Composable
private fun Page(vm: AppViewModel, p: Photo, isCurrent: Boolean, online: Boolean, onTap: () -> Unit, onPlay: () -> Unit) {
    val ctx = LocalContext.current
    val catalog = ctx.lenslift.engine.catalog
    var preview by remember(p.key) { mutableStateOf(catalog.previewFile(p.key).takeIf { it.isFile }) }
    var loading by remember(p.key) { mutableStateOf(false) }
    if (p.kind == "photo") {
        LaunchedEffect(p.key, isCurrent, online, p.onCamera) {
            if (preview == null && isCurrent && p.onCamera && online) {
                loading = true
                preview = vm.preview(p.key)
                loading = false
            }
        }
    }
    val thumb: File? = if (p.thumb) catalog.thumbFile(p.key) else null
    val full: Any? = when {
        p.kind != "photo" -> null
        preview != null -> preview
        p.isSaved -> Uri.parse(p.local)
        else -> null
    }
    Zoomable(onTap = onTap, enabled = full != null) {
        if (thumb != null) AsyncImage(model = thumb, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        if (full != null) AsyncImage(model = full, contentDescription = p.displayName, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            p.kind == "video" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (p.isSaved) {
                    IconButton(onClick = onPlay, modifier = Modifier.size(84.dp)) {
                        Icon(Icons.Filled.PlayCircle, "Play", Modifier.size(72.dp), tint = Color.White)
                    }
                } else {
                    Text("Save the video to play it.", color = Color.White.copy(alpha = 0.8f), modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(12.dp))
                }
            }
            loading -> SmallSpinner()
            full == null && thumb == null -> Text(
                if (!online && p.onCamera) "No preview while the camera is disconnected." else "No preview available.",
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}

/** Pinch and double-tap zoom that leaves single-finger swipes to the pager while not zoomed. */
@Composable
private fun Zoomable(onTap: () -> Unit, enabled: Boolean, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun clamp(o: Offset): Offset {
        val maxX = size.width * (scale - 1) / 2
        val maxY = size.height * (scale - 1) / 2
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }
            .pointerInput(enabled) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { pos ->
                        if (!enabled) return@detectTapGestures
                        if (scale > 1f) {
                            scale = 1f; offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = clamp(Offset((size.width / 2f - pos.x) * 1.5f, (size.height / 2f - pos.y) * 1.5f))
                        }
                    },
                )
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed > 1 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            offset = if (scale <= 1f) Offset.Zero else clamp(offset + event.calculatePan())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
    ) { content() }
}

// ---------------------------------------------------------------- details

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfoPanel(vm: AppViewModel, actions: UiActions, p: Photo, job: Job?, online: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val requested by vm.detailsRequested.collectAsStateWithLifecycle()
    val errors by vm.detailsErrors.collectAsStateWithLifecycle()
    var tagInput by rememberSaveable(p.key) { mutableStateOf("") }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(p.displayName, style = MaterialTheme.typography.titleLarge)
        Text(if (p.taken > 0) fmtDateTime(p.taken) else "Date unknown", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Status(if (p.isSaved) Icons.Filled.PhoneAndroid else Icons.Filled.Download, if (p.isSaved) "Saved" else "Not saved", p.isSaved)
            Status(if (p.onCamera) Icons.Filled.CameraAlt else Icons.Filled.CloudOff, if (p.onCamera) "On camera" else "Not listed by camera", p.onCamera)
            if (p.favorite) Status(Icons.Filled.Star, "Favorite", true)
            if (p.hidden) Status(Icons.Filled.VisibilityOff, "Hidden", false)
            if (!p.hasOriginal && p.onCamera) Status(Icons.Filled.Info, "Resized only", false)
            if (job != null) {
                val pct = if (job.total > 0) (job.bytes * 100 / job.total).toInt() else 0
                Status(Icons.Filled.Download, if (job.state == JobState.QUEUED) "Queued" else "Saving $pct%", true)
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!p.isSaved) {
                Button(onClick = { vm.save(listOf(p.key)) }, enabled = p.onCamera && job == null) {
                    Icon(Icons.Filled.Download, null); Spacer(Modifier.width(6.dp)); Text(if (job != null) "Saving…" else "Save original")
                }
            } else {
                FilledTonalButton(onClick = { actions.open(p) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(6.dp)); Text("Open") }
                OutlinedButton(onClick = { actions.share(listOf(p)) }) { Icon(Icons.Filled.Share, null); Spacer(Modifier.width(6.dp)); Text("Share") }
            }
            OutlinedButton(onClick = { vm.setFavorite(listOf(p.key), !p.favorite) }) {
                Icon(if (p.favorite) Icons.Filled.Star else Icons.Filled.StarBorder, null); Spacer(Modifier.width(6.dp)); Text(if (p.favorite) "Unfavorite" else "Favorite")
            }
            OutlinedButton(onClick = { vm.setHidden(listOf(p.key), !p.hidden) }) {
                Icon(if (p.hidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, null); Spacer(Modifier.width(6.dp)); Text(if (p.hidden) "Unhide" else "Hide")
            }
            if (p.isSaved) {
                OutlinedButton(onClick = { onClose(); actions.delete(listOf(p.key)) }) {
                    Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(6.dp))
                    Text("Delete from phone", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        SectionTitle("Shooting details")
        val ex = p.exif
        when {
            ex != null && !ex.isEmpty -> ExifGrid(ex) { url -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
            ex != null -> Muted("This file has no shooting details.")
            errors[p.key] != null -> Muted("Couldn't read the details: ${errors[p.key]}")
            p.key in requested -> Row(verticalAlignment = Alignment.CenterVertically) { SmallSpinner(); Spacer(Modifier.width(8.dp)); Muted("Reading shooting details…") }
            p.kind != "photo" -> Muted("Not available for videos.")
            else -> Muted("Shooting details are read from the original while the camera is connected, or once it is saved.")
        }

        SectionTitle("Tags")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (t in p.tags) {
                InputChip(
                    selected = false, onClick = { vm.editTagsOf(listOf(p.key), emptyList(), listOf(t)) }, label = { Text(t) },
                    trailingIcon = { Icon(Icons.Filled.Close, "Remove tag", Modifier.size(16.dp)) },
                )
            }
        }
        OutlinedTextField(
            value = tagInput, onValueChange = { tagInput = it }, singleLine = true,
            placeholder = { Text("Add a tag…") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                vm.editTagsOf(listOf(p.key), tagInput.split(','), emptyList())
                tagInput = ""
            }),
            modifier = Modifier.fillMaxWidth(),
        )

        SectionTitle("File")
        val mp = if (p.width > 0 && p.height > 0) " · %.1f MP".format(p.width * p.height / 1e6) else ""
        KeyValue("File", p.displayName)
        if (p.width > 0) KeyValue("Resolution", "${p.width} × ${p.height}$mp")
        KeyValue("Size", humanBytes(p.size))
        if (p.mime.isNotEmpty()) KeyValue("Type", p.mime)
        if (p.isSaved) KeyValue("Saved as", p.localName)
        if (p.firstSeen > 0) KeyValue("First seen", fmtStamp(p.firstSeen))
        if (!online && !p.isSaved && p.onCamera) Muted("Connect the camera to save this photo.")
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Status(icon: ImageVector, label: String, ok: Boolean) {
    AssistChip(
        onClick = {}, label = { Text(label) },
        leadingIcon = { Icon(icon, null, Modifier.size(16.dp)) },
        colors = if (ok) AssistChipDefaults.assistChipColors(leadingIconContentColor = MaterialTheme.colorScheme.primary) else AssistChipDefaults.assistChipColors(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExifGrid(e: Exif, openMap: (String) -> Unit) {
    val cells = buildList {
        if (e.exposure.isNotEmpty()) add("Shutter" to e.exposure)
        if (e.fnumber > 0) add("Aperture" to "ƒ/${fmtNum(e.fnumber)}")
        if (e.iso > 0) add("ISO" to e.iso.toString())
        if (e.focal > 0) {
            val eq = if (e.focal35 > 0 && e.focal35 != e.focal.roundToInt()) " (${e.focal35} mm eq.)" else ""
            add("Focal length" to "${fmtNum(e.focal)} mm$eq")
        }
        if (e.bias != 0.0) add("Exposure comp." to "${if (e.bias > 0) "+" else ""}${fmtNum(e.bias)} EV")
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((k, v) in cells) ExifCell(k, v)
    }
    if (e.lens.isNotEmpty()) ExifCell("Lens", e.lens, wide = true)
    if (e.model.isNotEmpty()) ExifCell("Camera", listOf(e.make, e.model).filter { it.isNotEmpty() }.joinToString(" "), wide = true)
    if (e.hasGps) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExifCell("Location", "%.5f, %.5f".format(e.lat, e.lon), wide = false)
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { openMap("geo:${e.lat},${e.lon}?q=${e.lat},${e.lon}") }) {
                Icon(Icons.Filled.Map, null); Spacer(Modifier.width(6.dp)); Text("Map")
            }
        }
    }
}

@Composable
private fun ExifCell(label: String, value: String, wide: Boolean = false) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = if (wide) Modifier.fillMaxWidth() else Modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(value, style = MaterialTheme.typography.titleSmall)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionTitle(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 10.dp))

@Composable
private fun Muted(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun KeyValue(k: String, v: String) {
    Row {
        Text(k, Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, style = MaterialTheme.typography.bodySmall)
    }
}
