package app.lenslift.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lenslift.MediaStoreStore
import app.lenslift.core.Job
import app.lenslift.core.JobState
import app.lenslift.core.humanBytes
import app.lenslift.core.humanDuration
import app.lenslift.lenslift
import coil3.compose.AsyncImage

/** The web portal's drawer: the transfer queue and the activity log. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen(vm: AppViewModel, tab: Int, onTab: (Int) -> Unit, onClose: () -> Unit) {
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    title = { Text(if (tab == 0) "Transfers" else "Activity") },
                )
                PrimaryTabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { onTab(0) }, text = { Text("Transfers") })
                    Tab(selected = tab == 1, onClick = { onTab(1) }, text = { Text("Activity") })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 0) Jobs(vm) else Activity(vm)
        }
    }
}

@Composable
private fun Jobs(vm: AppViewModel) {
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    val cam by vm.camera.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val order = mapOf(JobState.RUNNING to 0, JobState.QUEUED to 1, JobState.FAILED to 2, JobState.CANCELED to 3, JobState.DONE to 4)
    val sorted = jobs.sortedWith(compareBy<Job> { order[it.state] }.thenBy { if (it.state == JobState.QUEUED) it.id else -it.id })
    val active = sorted.filter { it.active }
    val total = active.sumOf { it.total }
    val done = active.sumOf { it.bytes }
    val speed = active.firstOrNull { it.state == JobState.RUNNING }?.speed ?: 0.0
    val finished = jobs.count { it.state == JobState.DONE }
    val failed = jobs.count { it.state == JobState.FAILED }
    val ctx = LocalContext.current
    val catalog = ctx.lenslift.engine.catalog

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (active.isNotEmpty()) {
                        Text("${plural(active.size, "original")} to go", style = MaterialTheme.typography.titleLarge)
                        LinearProgressIndicator(progress = { if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
                        Text(
                            buildString {
                                append("${humanBytes(done)} of ${humanBytes(total)}")
                                if (speed > 0) append(" · ${humanBytes(speed.toLong())}/s")
                                if (speed > 0) humanDuration((total - done) / speed).takeIf { it.isNotEmpty() }?.let { append(" · about $it left") }
                                if (!cam.online) append(" · waiting for the camera")
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(if (jobs.isEmpty()) "No transfers yet" else "All transfers finished", style = MaterialTheme.typography.titleLarge)
                        Text(
                            if (finished > 0) "${plural(finished, "original")} saved to Pictures/${MediaStoreStore.FOLDER}"
                            else "Select photos and choose Save, or tap “Save new” while the camera is connected.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (active.isNotEmpty()) TextButton(onClick = { vm.cancelAll() }) { Text("Cancel all") }
                        if (failed > 0) TextButton(onClick = { vm.engine.jobs.retryFailed() }) { Text("Retry failed") }
                        if (jobs.size > active.size) TextButton(onClick = { vm.clearFinished() }) { Text("Clear finished") }
                    }
                }
            }
        }
        items(sorted, key = { it.id }) { j ->
            val p = photos[j.key]
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    if (p?.thumb == true) AsyncImage(catalog.thumbFile(j.key), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(j.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    val pct = if (j.total > 0) (j.bytes.toFloat() / j.total).coerceIn(0f, 1f) else 0f
                    when (j.state) {
                        JobState.RUNNING -> if (j.total > 0) LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                        JobState.DONE -> LinearProgressIndicator(progress = { 1f }, modifier = Modifier.fillMaxWidth(), color = androidx.compose.ui.graphics.Color(0xFF3FB950))
                        JobState.FAILED -> LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error)
                        else -> Spacer(Modifier.height(4.dp))
                    }
                    val meta = when (j.state) {
                        JobState.RUNNING -> buildString {
                            append("${humanBytes(j.bytes)} of ${humanBytes(j.total)}")
                            if (j.speed > 0) append(" · ${humanBytes(j.speed.toLong())}/s · ${humanDuration((j.total - j.bytes) / j.speed)} left")
                        }
                        JobState.QUEUED -> if (cam.online) "Queued" else "Waiting for the camera"
                        JobState.DONE -> "Saved · ${humanBytes(j.total)}" + if (j.resized) " · resized version" else ""
                        JobState.FAILED -> j.error.ifEmpty { "Failed" }
                        JobState.CANCELED -> "Canceled"
                    }
                    Text(
                        meta, style = MaterialTheme.typography.bodySmall,
                        color = if (j.state == JobState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    j.active -> IconButton(onClick = { vm.cancelJob(j.id) }) { Icon(Icons.Filled.Close, "Cancel") }
                    j.state == JobState.FAILED || j.state == JobState.CANCELED -> IconButton(onClick = { vm.retryJob(j.id) }) { Icon(Icons.Filled.Refresh, "Retry") }
                    else -> Spacer(Modifier.width(48.dp))
                }
            }
        }
    }
}

@Composable
private fun Activity(vm: AppViewModel) {
    val lines by vm.log.collectAsStateWithLifecycle()
    val state = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) state.scrollToItem(lines.size - 1) }
    if (lines.isEmpty()) {
        Empty("Nothing yet", "Connection, scan and transfer events appear here.")
        return
    }
    LazyColumn(state = state, contentPadding = PaddingValues(12.dp)) {
        items(lines) { l ->
            Row {
                Text(fmtTime(l.time), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.width(10.dp))
                Text(l.text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
