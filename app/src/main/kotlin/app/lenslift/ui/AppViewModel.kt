package app.lenslift.ui

import android.app.Application
import android.app.PendingIntent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.lenslift.CameraNetwork
import app.lenslift.lenslift
import app.lenslift.core.CamState
import app.lenslift.core.Filter
import app.lenslift.core.Job
import app.lenslift.core.LibraryView
import app.lenslift.core.Photo
import app.lenslift.core.Sort
import app.lenslift.core.buildLibraryView
import app.lenslift.core.editTags
import app.lenslift.core.exportZip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A deletion Android wants the user to confirm (files not created by this install). */
data class DeleteRequest(val intent: PendingIntent, val keys: List<String>)

data class ZipProgress(val done: Int, val total: Int)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.lenslift
    val engine = ctx.engine
    val network: CameraNetwork = ctx.network
    val prefs = ctx.prefs

    val filter = MutableStateFlow(Filter())
    val sort = MutableStateFlow(prefs.sort)
    val tileSize = MutableStateFlow(prefs.tileSize)
    val selection = MutableStateFlow<Set<String>>(emptySet())
    private var anchor: String? = null

    val photos: StateFlow<Map<String, Photo>> = engine.catalog.photos
    val camera: StateFlow<CamState> = engine.camera.state
    val jobs: StateFlow<List<Job>> = engine.jobs.jobs
    val log = engine.log.lines
    val wifi = network.join
    val savedCameras = ctx.cameras.list

    fun forgetCamera(ssid: String) = ctx.cameras.forget(ssid)

    /** False while Android blocks the app's traffic to the camera (Android 17+, until the user allows it). */
    val localNetworkAllowed = MutableStateFlow(hasLocalNetworkAccess(app))

    /** Re-reads the permission, e.g. on resume: the user may have changed it in Settings. */
    fun refreshPermissions() {
        val now = hasLocalNetworkAccess(getApplication())
        if (now && !localNetworkAllowed.value) engine.camera.checkNow()
        localNetworkAllowed.value = now
    }

    val library: StateFlow<LibraryView> = combine(photos, filter, sort) { p, f, s -> buildLibraryView(p.values, f, s) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, LibraryView.EMPTY)

    /** The running or queued job of each photo. */
    val activeJobs: StateFlow<Map<String, Job>> = jobs.map { list -> list.filter { it.active }.associateBy { it.key } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Photos on the camera that aren't saved yet (ignoring hidden ones). */
    val unsaved: StateFlow<List<String>> = photos.map { m -> m.values.filter { it.onCamera && !it.isSaved && !it.hidden }.map { it.key } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val messages = Channel<String>(Channel.BUFFERED)
    val deleteRequests = Channel<DeleteRequest>(Channel.BUFFERED)
    val zipProgress = MutableStateFlow<ZipProgress?>(null)
    val detailsRequested = MutableStateFlow<Set<String>>(emptySet())
    val detailsErrors = MutableStateFlow<Map<String, String>>(emptyMap())

    fun say(msg: String) {
        messages.trySend(msg)
    }

    private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

    // ------------------------------------------------------------ filters

    fun setFilter(fn: (Filter) -> Filter) = filter.update(fn)

    fun setSort(s: Sort) {
        sort.value = s
        prefs.sort = s
    }

    fun setTileSize(dp: Int) {
        tileSize.value = dp
        prefs.tileSize = dp
    }

    // ------------------------------------------------------------ selection

    fun toggle(key: String) {
        selection.update { if (key in it) it - key else it + key }
        anchor = key
    }

    /** Long-press in selection mode: select everything between the last tapped photo and this one. */
    fun selectRange(key: String) {
        val shown = library.value.shown
        val a = shown.indexOfFirst { it.key == anchor }
        val b = shown.indexOfFirst { it.key == key }
        if (a < 0 || b < 0) return toggle(key)
        val (lo, hi) = if (a < b) a to b else b to a
        selection.update { it + shown.subList(lo, hi + 1).map(Photo::key) }
        anchor = key
    }

    fun selectAll() {
        val keys = library.value.shown.map { it.key }
        selection.update { if (keys.isNotEmpty() && it.containsAll(keys)) it - keys.toSet() else it + keys }
    }

    fun selectDay(day: String) {
        val keys = library.value.shown.filter { it.day == day }.map { it.key }
        selection.update { if (it.containsAll(keys)) it - keys.toSet() else it + keys }
    }

    fun clearSelection() {
        selection.value = emptySet()
        anchor = null
    }

    fun selected(): List<Photo> = selection.value.mapNotNull { photos.value[it] }

    // ------------------------------------------------------------ actions

    fun save(keys: Collection<String>) {
        val candidates = keys.mapNotNull { photos.value[it] }.filter { !it.isSaved && it.onCamera }
        if (candidates.isEmpty()) return say("Everything selected is already saved")
        val n = engine.jobs.enqueue(candidates.map { it.key })
        val skipped = keys.size - n
        say(
            "Queued ${plural(n, "original")}" +
                (if (skipped > 0) " ($skipped already saved or queued)" else "") +
                (if (camera.value.online) "" else " — they start when the camera connects"),
        )
    }

    fun saveAllUnsaved() = save(unsaved.value)

    fun setFavorite(keys: Collection<String>, on: Boolean) {
        engine.catalog.updateAll(keys) { it.copy(favorite = on) }
    }

    fun setHidden(keys: Collection<String>, on: Boolean) {
        engine.catalog.updateAll(keys) { it.copy(hidden = on) }
        if (on && filter.value.view != app.lenslift.core.View.HIDDEN) {
            selection.update { it - keys.toSet() }
            say("Hid ${plural(keys.size, "item")} — see them under Hidden")
        }
    }

    fun editTagsOf(keys: Collection<String>, add: List<String>, remove: List<String>) {
        engine.catalog.updateAll(keys) { it.copy(tags = editTags(it.tags, add, remove)) }
    }

    fun deleteLocal(keys: Collection<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            val local = keys.mapNotNull { photos.value[it] }.filter { it.isSaved }
            val needConsent = ArrayList<Photo>()
            var deleted = 0
            for (p in local) {
                if (engine.store.delete(p.local)) {
                    engine.catalog.update(p.key) { it.copy(local = "", localName = "") }
                    deleted++
                } else needConsent += p
            }
            if (deleted > 0) {
                engine.log.log("deleted ${plural(deleted, "saved original")}")
                say("Deleted ${plural(deleted, "file")}")
            }
            if (needConsent.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pi = MediaStore.createDeleteRequest(getApplication<Application>().contentResolver, needConsent.map { Uri.parse(it.local) })
                deleteRequests.trySend(DeleteRequest(pi, needConsent.map { it.key }))
            } else if (needConsent.isNotEmpty()) {
                say("Android didn't allow deleting ${plural(needConsent.size, "file")}; delete them in your gallery app")
            }
        }
    }

    /** After the user confirmed a [DeleteRequest]. */
    fun deleted(keys: List<String>) {
        engine.catalog.updateAll(keys) { it.copy(local = "", localName = "") }
        say("Deleted ${plural(keys.size, "file")}")
    }

    fun rescan() {
        if (!camera.value.online) return say("The camera is not connected")
        engine.camera.requestRescan()
    }

    fun finishTransfer() = viewModelScope.launch {
        try {
            engine.camera.finishTransfer()
            say("Told the camera the transfer is finished")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            say(e.message ?: "Couldn't reach the camera")
        }
    }

    fun readAllDetails() {
        val keys = photos.value.values.filter { it.exif == null && it.kind == "photo" && (it.isSaved || it.onCamera) }.map { it.key }
        val n = engine.camera.queueDetails(keys)
        say(if (n == 0) "No photos need their details read right now" else "Reading the shooting details of ${plural(n, "photo")}")
    }

    /** Reads one photo's shooting details right away, for the viewer. */
    fun requestDetails(key: String) {
        val p = photos.value[key] ?: return
        if (p.exif != null || p.kind != "photo" || key in detailsRequested.value) return
        if (!p.isSaved && !(p.onCamera && camera.value.online)) return
        detailsRequested.update { it + key }
        viewModelScope.launch {
            try {
                engine.camera.readDetails(key)
                detailsErrors.update { it - key }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                detailsErrors.update { it + (key to (e.message ?: "failed")) }
            } finally {
                detailsRequested.update { it - key }
            }
        }
    }

    suspend fun preview(key: String): File? = try {
        engine.camera.preview(key)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun exportZip(target: Uri, keys: List<String>) {
        val list = keys.mapNotNull { photos.value[it] }
        val missing = list.count { !it.isSaved && !(it.onCamera && camera.value.online) }
        if (missing > 0) say("${plural(missing, "item")} can't be included right now; see MISSING.txt in the ZIP")
        viewModelScope.launch {
            zipProgress.value = ZipProgress(0, list.size)
            try {
                val n = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(target, "w")?.use { out ->
                        exportZip(list, out, engine.store, engine.camera, engine.http) { d, t -> zipProgress.value = ZipProgress(d, t) }
                    } ?: throw java.io.IOException("Couldn't write the ZIP")
                }
                say("Exported ${plural(n, "file")} to the ZIP")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("ZIP export failed: ${e.message}")
            } finally {
                zipProgress.value = null
            }
        }
    }

    // ------------------------------------------------------------ Wi-Fi & settings

    fun connectWifi(ssid: String, password: String) {
        prefs.ssid = ssid
        prefs.password = password
        network.connect(ssid, password)
    }

    fun leaveWifi() {
        engine.camera.disconnect("returning to the usual Wi-Fi")
        network.leave()
        say("Left the camera's Wi-Fi")
    }

    fun saveSettings(host: String, allowResized: Boolean, verbose: Boolean) {
        prefs.host = host
        prefs.allowResized = allowResized
        prefs.verbose = verbose
        ctx.applySettings()
        engine.camera.checkNow()
    }

    // ------------------------------------------------------------ transfers

    fun cancelJob(id: Int) = engine.jobs.cancel(id)
    fun retryJob(id: Int) = engine.jobs.retry(id)
    fun cancelAll() = engine.jobs.cancelAll()
    fun clearFinished() = engine.jobs.clearFinished()
}

/** Android 17 needs ACCESS_LOCAL_NETWORK for apps targeting it; earlier versions allow local traffic. */
val LOCAL_NETWORK_PERMISSION: String? =
    if (Build.VERSION.SDK_INT >= 37) android.Manifest.permission.ACCESS_LOCAL_NETWORK else null

fun hasLocalNetworkAccess(ctx: android.content.Context): Boolean = LOCAL_NETWORK_PERMISSION == null ||
    androidx.core.content.ContextCompat.checkSelfPermission(ctx, LOCAL_NETWORK_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
