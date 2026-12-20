package app.lenslift.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Surface
import androidx.compose.material.icons.filled.Bolt
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lenslift.JoinPhase
import app.lenslift.MediaStoreStore
import app.lenslift.core.CamPhase
import app.lenslift.core.Photo
import app.lenslift.core.WifiCredentials
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** What the screens can ask the app shell to do. */
class UiActions(
    val openViewer: (key: String) -> Unit,
    val openTransfers: (tab: Int) -> Unit,
    val connect: () -> Unit,
    val settings: () -> Unit,
    val tag: (List<String>) -> Unit,
    val delete: (List<String>) -> Unit,
    val share: (List<Photo>) -> Unit,
    val open: (Photo) -> Unit,
    val zip: (List<String>) -> Unit,
    val cameraInfo: () -> Unit,
    val scanQr: () -> Unit,
    /** Asks for (or opens Settings to grant) local network access. */
    val allowLocalNetwork: () -> Unit = {},
    /** Rejoins a camera's Wi-Fi with the details saved the first time. */
    val quickConnect: (app.lenslift.SavedCamera) -> Unit = {},
    val leaveWifi: () -> Unit = {},
)

private class ViewerArgs(val keys: List<String>, val start: Int)

@Composable
fun LensliftApp(vm: AppViewModel = viewModel()) {
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var transfersTab by rememberSaveable { mutableStateOf(-1) }
    var viewer by remember { mutableStateOf<ViewerArgs?>(null) }
    var showConnect by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showCamera by rememberSaveable { mutableStateOf(false) }
    var tagTargets by remember { mutableStateOf<List<String>?>(null) }
    var deleteTargets by remember { mutableStateOf<List<String>?>(null) }
    var zipKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var scanning by rememberSaveable { mutableStateOf(false) }

    // Requesting a specific Wi-Fi network needs "Nearby devices" (Android 13+) or location (10-12).
    val wifiPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.NEARBY_WIFI_DEVICES
    else Manifest.permission.ACCESS_FINE_LOCATION
    // Android 12 only grants fine location when coarse is requested with it.
    val wifiPermissions = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) listOf(wifiPermission)
    else listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) +
        listOfNotNull(LOCAL_NETWORK_PERMISSION)
    val localAllowed by vm.localNetworkAllowed.collectAsStateWithLifecycle()

    // Android 17 blocks every packet to the camera until local network access is granted.
    LifecycleResumeEffect(Unit) {
        vm.refreshPermissions()
        onPauseOrDispose { }
    }
    var askedLocal by rememberSaveable { mutableStateOf(false) }
    val startupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshPermissions()
    }
    LaunchedEffect(Unit) {
        // One request for everything asked at launch: Android drops a second request made at the same time.
        val wanted = listOfNotNull(
            LOCAL_NETWORK_PERMISSION,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
        ).filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty() && !askedLocal) {
            askedLocal = true
            startupLauncher.launch(wanted.toTypedArray())
        }
    }
    val localLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        vm.refreshPermissions()
        if (!ok) vm.say("Lenslift can't reach the camera without access to devices on the local network")
    }
    val allowLocalNetwork: () -> Unit = allow@{
        val perm = LOCAL_NETWORK_PERMISSION ?: return@allow
        val activity = ctx as? android.app.Activity
        // After repeated denials Android no longer shows the prompt; only Settings can grant it then.
        if (askedLocal && activity != null && !activity.shouldShowRequestPermissionRationale(perm)) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) }
        } else {
            askedLocal = true
            localLauncher.launch(perm)
        }
    }
    var pendingJoin by remember { mutableStateOf<WifiCredentials?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val ok = ContextCompat.checkSelfPermission(ctx, wifiPermission) == PackageManager.PERMISSION_GRANTED
        vm.refreshPermissions()
        pendingJoin?.let { c ->
            if (!ok) vm.say("Without the ${if (Build.VERSION.SDK_INT >= 33) "Nearby devices" else "location"} permission Android may refuse to join; you can join the camera's Wi-Fi in Android's settings instead")
            vm.connectWifi(c.ssid, c.password)
        }
        pendingJoin = null
    }
    val join: (WifiCredentials) -> Unit = { c ->
        if (wifiPermissions.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }) {
            vm.connectWifi(c.ssid, c.password)
        } else {
            pendingJoin = c
            permissionLauncher.launch(wifiPermissions.toTypedArray())
        }
    }

    LaunchedEffect(Unit) {
        for (m in vm.messages) {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(m)
        }
    }

    var pendingDelete by remember { mutableStateOf<List<String>>(emptyList()) }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) vm.deleted(pendingDelete)
        pendingDelete = emptyList()
    }
    LaunchedEffect(Unit) {
        for (req in vm.deleteRequests) {
            pendingDelete = req.keys
            deleteLauncher.launch(IntentSenderRequest.Builder(req.intent.intentSender).build())
        }
    }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportZip(uri, zipKeys)
    }

    val actions = UiActions(
        openViewer = { key ->
            val keys = vm.library.value.shown.map { it.key }
            val i = keys.indexOf(key)
            if (i >= 0) viewer = ViewerArgs(keys, i)
        },
        openTransfers = { transfersTab = it },
        connect = { showConnect = true },
        settings = { showSettings = true },
        tag = { tagTargets = it },
        delete = { deleteTargets = it },
        share = { share(ctx, it) },
        open = { open(ctx, it) },
        zip = { keys ->
            zipKeys = keys
            zipLauncher.launch("photos-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")) + ".zip")
        },
        cameraInfo = { showCamera = true },
        scanQr = { scanning = true },
        allowLocalNetwork = allowLocalNetwork,
        quickConnect = { c -> join(WifiCredentials(c.ssid, c.password, c.model)) },
        leaveWifi = { vm.leaveWifi() },
    )

    LibraryScreen(vm, actions, snackbar)

    if (transfersTab >= 0) {
        BackHandler { transfersTab = -1 }
        TransfersScreen(vm, transfersTab, onTab = { transfersTab = it }, onClose = { transfersTab = -1 })
    }
    viewer?.let { v ->
        BackHandler { viewer = null }
        ViewerScreen(vm, actions, v.keys, v.start, onClose = { viewer = null })
    }

    if (scanning) {
        BackHandler { scanning = false }
        QrScanner(
            onResult = { c ->
                scanning = false
                vm.say("Found ${c.ssid}")
                showConnect = true
                join(c)
            },
            onClose = { scanning = false },
        )
    }

    if (showConnect) ConnectDialog(vm, join, onScan = { showConnect = false; scanning = true }, onAllowLocal = allowLocalNetwork) { showConnect = false }
    if (showSettings) SettingsDialog(vm) { showSettings = false }
    if (showCamera) CameraDialog(vm, actions) { showCamera = false }
    tagTargets?.let { keys -> TagDialog(vm, keys) { tagTargets = null } }
    deleteTargets?.let { keys -> DeleteDialog(vm, keys) { deleteTargets = null } }
    val zip by vm.zipProgress.collectAsStateWithLifecycle()
    zip?.let { z ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Exporting ZIP") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Text("${z.done} of ${z.total} files")
                }
            },
        )
    }
}

private fun share(ctx: Context, photos: List<Photo>) {
    val saved = photos.filter { it.isSaved }
    if (saved.isEmpty()) return
    val uris = ArrayList(saved.map { Uri.parse(it.local) })
    val mime = saved.map { it.mime.ifEmpty { MediaStoreStore.guessMime(it.name) } }.distinct().singleOrNull() ?: "*/*"
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    intent.type = mime
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(intent, null))
}

private fun open(ctx: Context, p: Photo) {
    if (!p.isSaved) return
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(p.local), p.mime.ifEmpty { MediaStoreStore.guessMime(p.name) })
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}

// ---------------------------------------------------------------- dialogs

@Composable
internal fun ConnectDialog(
    vm: AppViewModel,
    onJoin: (WifiCredentials) -> Unit,
    onScan: () -> Unit,
    onAllowLocal: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val join by vm.wifi.collectAsStateWithLifecycle()
    val cam by vm.camera.collectAsStateWithLifecycle()
    val localAllowed by vm.localNetworkAllowed.collectAsStateWithLifecycle()
    // Refilled when a scanned QR code starts a join.
    var ssid by remember(join.ssid) { mutableStateOf(vm.prefs.ssid.ifEmpty { "DIRECT-" }) }
    var password by remember(join.ssid) { mutableStateOf(vm.prefs.password) }
    var reveal by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(cam.online) { if (cam.online && join.phase == JoinPhase.JOINED) onDismiss() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect to the camera") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "On the camera: MENU → Network → Send to Smartphone Func. → Send to Smartphone. " +
                        "It then shows a QR code with its Wi-Fi name (SSID) and password: scan it, enter the details here, " +
                        "or join that network in Android's Wi-Fi settings.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                // Cameras joined before: one tap rejoins; the × forgets one.
                val saved by vm.savedCameras.collectAsStateWithLifecycle()
                if (saved.isNotEmpty()) {
                    Text("Saved cameras", style = MaterialTheme.typography.titleSmall)
                    saved.forEach { c ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            onClick = { onJoin(WifiCredentials(c.ssid, c.password, c.model)) },
                        ) {
                            Row(Modifier.padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Bolt, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(c.label, style = MaterialTheme.typography.titleSmall)
                                    Text(c.ssid, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { vm.forgetCamera(c.ssid) }) { Icon(Icons.Filled.Close, "Forget ${c.label}") }
                            }
                        }
                    }
                }
                BrandButton("Scan QR code", onScan, Modifier.fillMaxWidth(), icon = Icons.Filled.QrCodeScanner, compact = true)
                OutlinedTextField(
                    value = ssid, onValueChange = { ssid = it }, singleLine = true,
                    label = { Text("SSID") }, placeholder = { Text("DIRECT-xxxx:ILCE-6600") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, singleLine = true,
                    label = { Text("Password") },
                    visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { reveal = !reveal }) {
                            Icon(if (reveal) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = "Show password")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (join.phase == JoinPhase.JOINED && !localAllowed) {
                    Text(
                        "${join.message}, but Android blocks Lenslift from talking to the camera until you allow access to devices on the local network.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = onAllowLocal) { Text("Allow local network access") }
                } else if (join.phase != JoinPhase.IDLE) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (join.phase == JoinPhase.JOINING || (join.phase == JoinPhase.JOINED && !cam.online)) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        val msg = when {
                            join.phase != JoinPhase.JOINED || cam.online -> join.message
                            cam.phase == CamPhase.CONNECTING -> "${join.message}; connecting to the camera…"
                            cam.phase == CamPhase.WAITING && cam.unreachable.isNotEmpty() ->
                                "${join.message}; looking for the camera… (${cam.unreachable})"
                            cam.message.isNotEmpty() && cam.message != "Waiting for the camera" -> "${join.message}. ${cam.message}"
                            else -> "${join.message}; looking for the camera…"
                        }
                        Text(
                            msg, style = MaterialTheme.typography.bodySmall,
                            color = if (join.phase == JoinPhase.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Settings.Panel.ACTION_WIFI)) }
                        .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } }
                }) { Text("Open Wi-Fi settings instead") }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ssid.trim().length > 1 && join.phase != JoinPhase.JOINING,
                onClick = { onJoin(WifiCredentials(ssid.trim(), password)) },
            ) { Text("Connect") }
        },
        dismissButton = {
            if (join.phase == JoinPhase.JOINED || join.phase == JoinPhase.JOINING) {
                TextButton(onClick = { vm.leaveWifi(); onDismiss() }) { Text("Disconnect") }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

@Composable
internal fun SettingsDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var host by rememberSaveable { mutableStateOf(vm.prefs.host) }
    var resized by rememberSaveable { mutableStateOf(vm.prefs.allowResized) }
    var verbose by rememberSaveable { mutableStateOf(vm.prefs.verbose) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SwitchRow(
                    "Save resized versions",
                    "When the camera offers no original (Sending Target Size set to 2M), save the largest resized version instead of failing.",
                    resized,
                ) { resized = it }
                SwitchRow("Verbose activity log", "Log every request detail, for troubleshooting.", verbose) { verbose = it }
                OutlinedTextField(
                    value = host, onValueChange = { host = it }, singleLine = true,
                    label = { Text("Camera address (optional)") },
                    placeholder = { Text("192.168.122.1") },
                    supportingText = { Text("An IP or a description URL like http://…/DmsDescPush.xml, tried besides automatic discovery.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Originals are saved to Pictures/${MediaStoreStore.FOLDER}/<day> (videos to Movies/${MediaStoreStore.FOLDER}).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { vm.saveSettings(host.trim(), resized, verbose); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun CameraDialog(vm: AppViewModel, actions: UiActions, onDismiss: () -> Unit) {
    val cam by vm.camera.collectAsStateWithLifecycle()
    val join by vm.wifi.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (cam.online) cam.model.ifEmpty { "Camera" } else "Camera not connected") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val rows = buildList {
                    if (cam.firmware.isNotEmpty()) add("Firmware" to cam.firmware)
                    if (cam.address.isNotEmpty()) add("Address" to cam.address)
                    if (cam.online) add("Listed" to plural(cam.listed, "item"))
                    if (cam.lastScan > 0) add("Last scan" to fmtTime(cam.lastScan))
                    if (cam.thumbsPending > 0) add("Thumbnails left" to cam.thumbsPending.toString())
                    if (cam.detailsPending > 0) add("Details left" to cam.detailsPending.toString())
                    if (join.phase != JoinPhase.IDLE) add("Wi-Fi" to join.message)
                }
                if (cam.message.isNotEmpty()) Text(cam.message, style = MaterialTheme.typography.bodyMedium)
                for ((k, v) in rows) {
                    Row {
                        Text(k, Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Text(v, Modifier.weight(0.6f), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!cam.online) {
                    Text(
                        "Put the camera in Send to Smartphone mode and join its Wi-Fi; Lenslift connects by itself.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (cam.online) TextButton(onClick = { vm.rescan(); onDismiss() }) { Text("Rescan") }
            else TextButton(onClick = { onDismiss(); actions.connect() }) { Text("Connect…") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onDismiss(); actions.openTransfers(1) }) { Text("Activity") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagDialog(vm: AppViewModel, keys: List<String>, onDismiss: () -> Unit) {
    val photos by vm.photos.collectAsStateWithLifecycle()
    val lib by vm.library.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val counts = keys.mapNotNull { photos[it] }.flatMap { it.tags }.groupingBy { it }.eachCount().toSortedMap()
    val suggestions = lib.allTags.filter { it !in counts }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tags") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "${plural(keys.size, "item")} selected. Tap a tag to remove it from all of them.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (counts.isEmpty()) Text("No tags yet.", style = MaterialTheme.typography.bodySmall)
                    for ((t, n) in counts) {
                        InputChip(
                            selected = false, onClick = { vm.editTagsOf(keys, emptyList(), listOf(t)) },
                            label = { Text("$t  $n") },
                            trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Remove", Modifier.size(16.dp)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, singleLine = true,
                    label = { Text("Add tags (comma separated)") }, placeholder = { Text("e.g. holiday, portfolio") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (suggestions.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (t in suggestions.take(12)) {
                            AssistChip(onClick = { vm.editTagsOf(keys, listOf(t), emptyList()) }, label = { Text("+ $t") })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.editTagsOf(keys, input.split(','), emptyList())
                onDismiss()
            }) { Text(if (input.isBlank()) "Done" else "Add tags") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DeleteDialog(vm: AppViewModel, keys: List<String>, onDismiss: () -> Unit) {
    val photos by vm.photos.collectAsStateWithLifecycle()
    val local = keys.mapNotNull { photos[it] }.filter { it.isSaved }
    if (local.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val onCam = local.count { it.onCamera }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete ${plural(local.size, "saved original")}?") },
        text = {
            Text(
                if (onCam == local.size) "They are removed from this phone and stay on the camera."
                else "${local.size - onCam} of them are no longer listed by the camera, so this may be your only copy.",
            )
        },
        confirmButton = {
            TextButton(onClick = { vm.deleteLocal(local.map { it.key }); onDismiss() }) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
