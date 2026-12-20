package app.lenslift.ui

import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.core.animateDpAsState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lenslift.core.CamPhase
import app.lenslift.core.CamState
import app.lenslift.core.Job
import app.lenslift.core.JobState
import app.lenslift.core.Kind
import app.lenslift.core.LibraryView
import app.lenslift.core.Photo
import app.lenslift.core.Sort
import app.lenslift.core.View
import app.lenslift.core.humanBytes
import coil3.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: AppViewModel, actions: UiActions, snackbar: SnackbarHostState) {
    val lib by vm.library.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val cam by vm.camera.collectAsStateWithLifecycle()
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    val activeJobs by vm.activeJobs.collectAsStateWithLifecycle()
    val unsaved by vm.unsaved.collectAsStateWithLifecycle()
    val tileSize by vm.tileSize.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val selecting = selection.isNotEmpty()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()

    BackHandler(enabled = selecting) { vm.clearSelection() }
    BackHandler(enabled = !selecting && searching) {
        searching = false
        vm.setFilter { it.copy(query = "") }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            if (selecting) {
                SelectionBar(vm, selection.mapNotNull { photos[it] }, lib)
            } else {
                MainBar(
                    vm, actions, cam, searching, filter.query,
                    activeCount = jobs.count { it.active },
                    filtersActive = filter.kind != Kind.ALL || filter.day != null || filter.tag != null || filter.lens != null ||
                        filter.from.isNotEmpty() || filter.to.isNotEmpty(),
                    onSearch = { searching = it; if (!it) vm.setFilter { f -> f.copy(query = "") } },
                    onFilters = { showFilters = true },
                    scroll = scroll,
                )
            }
        },
        bottomBar = { if (selecting) SelectionActions(vm, actions, selection.mapNotNull { photos[it] }) },
        floatingActionButton = {
            AnimatedVisibility(
                !selecting && cam.online && unsaved.isNotEmpty(),
                enter = androidx.compose.animation.scaleIn() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.fadeOut(),
            ) {
                BrandButton("Save ${unsaved.size} new", { vm.saveAllUnsaved() }, icon = Icons.Filled.Download)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        val localAllowed by vm.localNetworkAllowed.collectAsStateWithLifecycle()
        val join by vm.wifi.collectAsStateWithLifecycle()
        val saved by vm.savedCameras.collectAsStateWithLifecycle()
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (lib.total == 0 && !cam.online) {
                // Nothing to show yet: the first-run screen is the whole page.
                if (!localAllowed) LocalNetworkBanner(actions)
                WelcomeScreen(saved, join, cam, localAllowed, actions)
                return@Column
            }
            ViewChips(lib, filter.view) { v -> vm.setFilter { it.copy(view = v) } }
            ActiveFilters(vm)
            when {
                !localAllowed -> LocalNetworkBanner(actions)
                !cam.online && cam.phase != app.lenslift.core.CamPhase.CONNECTING -> ConnectCard(saved, join, cam, localAllowed, actions)
                else -> Banner(cam, lib.total, actions)
            }
            if (lib.shown.isEmpty() && lib.total > 0) {
                Empty("Nothing matches", "Try a different search or clear the filters.") {
                    TextButton(onClick = { vm.setFilter { app.lenslift.core.Filter() }; searching = false }) { Text("Clear filters") }
                }
            } else {
                PhotoGrid(vm, actions, lib, sort, selection, activeJobs, tileSize)
            }
        }
    }

    if (showFilters) FilterSheet(vm) { showFilters = false }
}

// ---------------------------------------------------------------- top bars

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainBar(
    vm: AppViewModel,
    actions: UiActions,
    cam: CamState,
    searching: Boolean,
    query: String,
    activeCount: Int,
    filtersActive: Boolean,
    onSearch: (Boolean) -> Unit,
    onFilters: () -> Unit,
    scroll: androidx.compose.material3.TopAppBarScrollBehavior,
) {
    var menu by remember { mutableStateOf(false) }
    val join by vm.wifi.collectAsStateWithLifecycle()
    TopAppBar(
        scrollBehavior = scroll,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        navigationIcon = {
            if (searching) IconButton(onClick = { onSearch(false) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search") }
        },
        title = {
            if (searching) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                TextField(
                    value = query,
                    onValueChange = { q -> vm.setFilter { it.copy(query = q) } },
                    placeholder = { Text("Name, date, tag, lens, iso800, 35mm, f2.8…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {}),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { vm.setFilter { it.copy(query = "") } }) { Icon(Icons.Filled.Close, "Clear") }
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            } else {
                Row(
                    Modifier.clip(MaterialTheme.shapes.small).combinedClickable(onClick = actions.cameraInfo).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LogoMark(34.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Lenslift", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        StatusLine(cam, join)
                    }
                }
            }
        },
        actions = {
            if (!searching) IconButton(onClick = { onSearch(true) }) { Icon(Icons.Filled.Search, "Search") }
            IconButton(onClick = onFilters) {
                BadgedBox(badge = { if (filtersActive) Badge() }) { Icon(Icons.Filled.FilterList, "Filters and sorting") }
            }
            IconButton(onClick = { actions.openTransfers(0) }) {
                BadgedBox(badge = { if (activeCount > 0) Badge { Text("$activeCount") } }) { Icon(Icons.Filled.Download, "Transfers") }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val item = @Composable { text: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit ->
                        DropdownMenuItem(
                            text = { Text(text) }, enabled = enabled,
                            leadingIcon = { Icon(icon, null) },
                            onClick = { menu = false; onClick() },
                        )
                    }
                    if (join.phase == app.lenslift.JoinPhase.JOINED || join.phase == app.lenslift.JoinPhase.JOINING) {
                        item("Leave the camera's Wi-Fi", Icons.Filled.WifiOff, true) { vm.leaveWifi() }
                    } else {
                        item("Scan the camera's QR code", Icons.Filled.QrCodeScanner, true, actions.scanQr)
                        item("Connect to camera Wi-Fi…", Icons.Filled.Wifi, true, actions.connect)
                    }
                    item("Rescan the camera", Icons.Filled.Refresh, cam.online) { vm.rescan() }
                    item("Read shooting details for all", Icons.Filled.Info, true) { vm.readAllDetails() }
                    item("Finish transfer on camera", Icons.Filled.Done, cam.online) { vm.finishTransfer() }
                    HorizontalDivider()
                    item("Activity log", Icons.AutoMirrored.Filled.List, true) { actions.openTransfers(1) }
                    item("Settings", Icons.Filled.Settings, true, actions.settings)
                }
            }
        },
    )
}

@Composable
private fun CameraStatus(cam: CamState) {
    val (color, label) = when (cam.phase) {
        CamPhase.CONNECTED -> Color(0xFF3FB950) to buildString {
            append(cam.model.ifEmpty { "Camera" }).append(" · ").append(plural(cam.listed, "item"))
            if (cam.thumbsPending > 0) append(" · ${cam.thumbsPending} thumbnails left")
        }
        CamPhase.SCANNING -> Amber to "Scanning… ${cam.scanned}"
        CamPhase.CONNECTING -> Amber to "Connecting…"
        CamPhase.WAITING -> MaterialTheme.colorScheme.outline to "Waiting for camera"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(vm: AppViewModel, sel: List<Photo>, lib: LibraryView) {
    val size = sel.sumOf { it.size }
    val notLocal = sel.count { !it.isSaved }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, "Clear selection") } },
        title = {
            Column {
                Text("${sel.size} selected")
                Text(
                    humanBytes(size) + if (notLocal > 0 && notLocal != sel.size) " · $notLocal not saved" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        actions = {
            val all = lib.shown.isNotEmpty() && lib.shown.all { p -> sel.any { it.key == p.key } }
            IconButton(onClick = vm::selectAll) { Icon(Icons.Filled.SelectAll, if (all) "Select none" else "Select all") }
        },
    )
}

@Composable
private fun SelectionActions(vm: AppViewModel, actions: UiActions, sel: List<Photo>) {
    val keys = sel.map { it.key }
    val allFav = sel.isNotEmpty() && sel.all { it.favorite }
    val allHidden = sel.isNotEmpty() && sel.all { it.hidden }
    BottomAppBar {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ActionIcon(Icons.Filled.Download, "Save", sel.any { !it.isSaved && it.onCamera }) { vm.save(keys) }
            ActionIcon(if (allFav) Icons.Filled.StarBorder else Icons.Filled.Star, if (allFav) "Unfavorite" else "Favorite", true) {
                vm.setFavorite(keys, !allFav)
            }
            ActionIcon(Icons.AutoMirrored.Filled.Label, "Tag", true) { actions.tag(keys) }
            ActionIcon(Icons.Filled.VisibilityOff, if (allHidden) "Unhide" else "Hide", true) { vm.setHidden(keys, !allHidden) }
            ActionIcon(Icons.Filled.Share, "Share", sel.any { it.isSaved }) { actions.share(sel) }
            ActionIcon(Icons.Filled.Archive, "ZIP", true) { actions.zip(keys) }
            ActionIcon(Icons.Filled.Delete, "Delete", sel.any { it.isSaved }) { actions.delete(keys) }
        }
    }
}

@Composable
private fun ActionIcon(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, enabled = enabled) { Icon(icon, contentDescription = label) }
        Text(
            label, style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

// ---------------------------------------------------------------- filters row & banner

@Composable
private fun ViewChips(lib: LibraryView, view: View, onPick: (View) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(View.entries) { v ->
            val n = lib.viewCounts[v] ?: 0
            if (v == View.HIDDEN && n == 0 && view != View.HIDDEN) return@items
            PillTab(v.label, n, view == v) { onPick(if (view == v && v != View.ALL) View.ALL else v) }
        }
    }
}

@Composable
private fun ActiveFilters(vm: AppViewModel) {
    val f by vm.filter.collectAsStateWithLifecycle()
    val chips = buildList<Pair<String, () -> Unit>> {
        if (f.kind != Kind.ALL) add(f.kind.label to { vm.setFilter { it.copy(kind = Kind.ALL) } })
        f.day?.let { add(fmtShortDay(it) to { vm.setFilter { x -> x.copy(day = null) } }) }
        if (f.from.isNotEmpty() || f.to.isNotEmpty()) {
            add("${if (f.from.isEmpty()) "…" else fmtShortDay(f.from)} – ${if (f.to.isEmpty()) "…" else fmtShortDay(f.to)}" to { vm.setFilter { it.copy(from = "", to = "") } })
        }
        f.tag?.let { add("#$it" to { vm.setFilter { x -> x.copy(tag = null) } }) }
        f.lens?.let { add(it to { vm.setFilter { x -> x.copy(lens = null) } }) }
    }
    AnimatedVisibility(chips.isNotEmpty()) {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chips) { (label, clear) ->
                InputChip(
                    selected = true, onClick = clear, label = { Text(label) },
                    trailingIcon = { Icon(Icons.Filled.Close, "Remove filter", Modifier.size(16.dp)) },
                )
            }
        }
    }
}

/** Android 17+: without this permission every request to the camera is silently dropped. */
@Composable
private fun LocalNetworkBanner(actions: UiActions) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Filled.Wifi, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Allow local network access", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                Text(
                    "The camera is a device on its own Wi-Fi network. Android blocks Lenslift from talking to it until you allow " +
                        "access to devices on the local network.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer,
                )
                TextButton(onClick = actions.allowLocalNetwork, contentPadding = PaddingValues(0.dp)) { Text("Allow") }
            }
        }
    }
}

@Composable
private fun Banner(cam: CamState, total: Int, actions: UiActions) {
    val (icon, title, body) = when {
        cam.online && cam.listed == 0 && cam.phase != CamPhase.SCANNING -> Triple(
            Icons.Filled.Info, null,
            "The camera is connected but lists nothing. In Select on This Device mode it only shares the photos you picked; " +
                "Select on Smartphone lets this phone browse the camera's photos.",
        )
        cam.online || cam.phase == CamPhase.CONNECTING -> return
        total == 0 -> Triple(
            Icons.Filled.CameraAlt, "Connect your camera",
            "1. On the camera: MENU → Network → Send to Smartphone Func. → Send to Smartphone, then Select on Smartphone " +
                "to browse its photos here (or Select on This Device to share only the ones you pick).\n" +
                "2. Join the camera's DIRECT-xxxx Wi-Fi, here or in Android's Wi-Fi settings.\n" +
                "3. Lenslift connects by itself and lists everything the camera shares.",
        )
        else -> Triple(
            Icons.Filled.CloudOff, null,
            "Camera not connected. You're looking at your saved library; queued transfers continue when the camera is back.",
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (!cam.online) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TextButton(onClick = actions.scanQr, contentPadding = PaddingValues(0.dp)) {
                            Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scan QR code")
                        }
                        TextButton(onClick = actions.connect, contentPadding = PaddingValues(0.dp)) {
                            Icon(Icons.Filled.Wifi, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Enter Wi-Fi details")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Empty(title: String, body: String, action: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.Search, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action()
    }
}

// ---------------------------------------------------------------- grid

private sealed interface Cell {
    data class Header(val day: String, val count: Int, val bytes: Long) : Cell
    data class Tile(val photo: Photo) : Cell
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGrid(
    vm: AppViewModel,
    actions: UiActions,
    lib: LibraryView,
    sort: Sort,
    selection: Set<String>,
    activeJobs: Map<String, Job>,
    tileSize: Int,
) {
    val cells: List<Cell> = remember(lib.shown, sort) {
        if (sort == Sort.NEWEST || sort == Sort.OLDEST) {
            buildList<Cell> {
                var i = 0
                val shown = lib.shown
                while (i < shown.size) {
                    val day = shown[i].day
                    var j = i
                    while (j < shown.size && shown[j].day == day) j++
                    val group = shown.subList(i, j)
                    add(Cell.Header(day, group.size, group.sumOf { it.size }))
                    group.forEach { add(Cell.Tile(it)) }
                    i = j
                }
            }
        } else lib.shown.map<Photo, Cell> { Cell.Tile(it) }
    }
    val haptics = LocalHapticFeedback.current
    val state = rememberLazyGridState()
    val selecting = selection.isNotEmpty()
    LazyVerticalGrid(
        state = state,
        columns = GridCells.Adaptive(tileSize.dp),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(
            cells,
            key = { c -> if (c is Cell.Header) "h:${c.day}" else (c as Cell.Tile).photo.key },
            span = { c -> if (c is Cell.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
            contentType = { c -> if (c is Cell.Header) 0 else 1 },
        ) { c ->
            when (c) {
                is Cell.Header -> DayHeader(c, onSelect = { vm.selectDay(c.day) })
                is Cell.Tile -> Tile(
                    c.photo, c.photo.key in selection, selecting, activeJobs[c.photo.key],
                    onClick = { if (selecting) vm.toggle(c.photo.key) else actions.openViewer(c.photo.key) },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (selecting) vm.selectRange(c.photo.key) else vm.toggle(c.photo.key)
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun DayHeader(h: Cell.Header, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(dayTitle(h.day), style = MaterialTheme.typography.titleMedium)
            Text(
                listOfNotNull(daySubtitle(h.day), plural(h.count, "item"), humanBytes(h.bytes)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onSelect) { Text("Select day") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(
    p: Photo,
    selected: Boolean,
    selecting: Boolean,
    job: Job?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val model: Any? = remember(p.key, p.thumb, p.local) {
        when {
            // MediaStore keeps sharp thumbnails of saved files; the camera's are 160 px.
            p.isSaved -> android.net.Uri.parse(p.local)
            p.thumb -> ctx.lenslift().engine.catalog.thumbFile(p.key)
            else -> null
        }
    }
    // Selected tiles sink into a rounded frame, like prints lifted off a light table.
    val inset by animateDpAsState(if (selected) 10.dp else 0.dp, label = "inset")
    val corner by animateDpAsState(if (selected) 14.dp else 10.dp, label = "corner")
    Box(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Amber.copy(alpha = 0.22f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Select"),
    ) {
      Box(
        Modifier.fillMaxSize().padding(inset).clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
      ) {
        if (model != null) {
            // A saved file deleted outside the app falls back to the camera's thumbnail.
            val fallback = if (p.isSaved && p.thumb) {
                coil3.compose.rememberAsyncImagePainter(ctx.lenslift().engine.catalog.thumbFile(p.key))
            } else null
            AsyncImage(
                model = model, contentDescription = p.displayName, contentScale = ContentScale.Crop,
                error = fallback,
                modifier = Modifier.fillMaxSize(),
                alpha = if (p.hidden) 0.45f else 1f,
            )
        } else {
            Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(if (p.kind == "video") Icons.Filled.Movie else Icons.Filled.Image, null, tint = MaterialTheme.colorScheme.outline)
                Text(p.displayName, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
      }

        // Badges: favorite, video, saved / not on camera, hidden.
        Row(
            Modifier.align(Alignment.TopEnd).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (p.favorite) TileBadge(Icons.Filled.Star, Gold)
            if (p.kind == "video") TileBadge(Icons.Filled.PlayArrow, Color.White)
            if (p.isSaved) TileBadge(Icons.Filled.Check, Online)
            else if (!p.onCamera) TileBadge(Icons.Filled.CloudOff, Color(0xFFFFA198))
            if (p.hidden) TileBadge(Icons.Filled.VisibilityOff, Color.White)
        }
        if (selecting) {
            val desc = if (selected) "Selected" else "Not selected"
            Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp).clip(CircleShape)
                    .then(
                        if (selected) Modifier.background(BrandGradient)
                        else Modifier.background(Color.Black.copy(alpha = 0.25f)).border(1.5.dp, Color.White.copy(alpha = 0.9f), CircleShape),
                    )
                    .semantics { contentDescription = desc },
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(Icons.Filled.Check, null, tint = Color(0xFF2B1700), modifier = Modifier.size(15.dp))
            }
        }
        if (job != null) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f))))
                    .padding(horizontal = 6.dp, vertical = 5.dp),
            ) {
                BrandProgress(
                    if (job.state == JobState.QUEUED || job.total <= 0) null else job.bytes.toFloat() / job.total,
                    Modifier.fillMaxWidth(), height = 3.dp,
                )
            }
        }
    }
}

@Composable
private fun TileBadge(icon: ImageVector, tint: Color) {
    Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.5f)) {
        Icon(icon, null, tint = tint, modifier = Modifier.padding(3.5.dp).size(12.dp))
    }
}

private fun android.content.Context.lenslift() = applicationContext as app.lenslift.LensliftApplication

@Composable
fun SmallSpinner() = CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)

private val longDay = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG)

private fun recent(day: String): java.time.LocalDate? {
    val d = runCatching { java.time.LocalDate.parse(day) }.getOrNull() ?: return null
    val today = java.time.LocalDate.now()
    return d.takeIf { !it.isAfter(today) && it.isAfter(today.minusDays(7)) }
}

private fun weekday(d: java.time.LocalDate) = d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())

/** "Today", "Yesterday" or the weekday within the last week; otherwise the date. */
private fun dayTitle(day: String): String {
    val today = java.time.LocalDate.now()
    recent(day)?.let { d ->
        return when (d) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> weekday(d)
        }
    }
    return runCatching { java.time.LocalDate.parse(day).format(longDay) }.getOrDefault(fmtDay(day))
}

/** The other half: the date under a weekday title, or the weekday under a date. */
private fun daySubtitle(day: String): String? {
    if (recent(day) != null) return fmtShortDay(day)
    return runCatching { weekday(java.time.LocalDate.parse(day)) }.getOrNull()
}
