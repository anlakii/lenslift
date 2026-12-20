package app.lenslift.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/** The camera session ended (or never started). */
class OfflineException(cause: Throwable? = null) : IOException("The camera is not connected", cause)

data class Settings(
    /** Camera IP or description URL to try besides SSDP; empty for the default. */
    val host: String = "",
    /** Save the largest resized version when the camera offers no original. */
    val allowResized: Boolean = false,
    val discoverTimeoutMs: Long = 3_000,
)

/** A connected camera: valid until [job] completes. */
class Session(val device: Device, val cd: ContentDirectory, val job: Job)

/** The latest log lines, for the Activity screen. */
class AppLog(private val echo: (String) -> Unit = {}) {
    private val _lines = MutableStateFlow<List<LogLine>>(emptyList())
    val lines: StateFlow<List<LogLine>> = _lines.asStateFlow()
    @Volatile var verbose = false

    fun log(text: String) {
        echo(text)
        val line = LogLine(System.currentTimeMillis(), text)
        _lines.update { (it + line).takeLast(500) }
    }

    fun debug(text: String) {
        if (verbose) log("  · $text")
    }
}

/**
 * Keeps a connection to the camera's media server: waits for the camera to
 * appear, scans what it lists, fetches thumbnails and shooting details in
 * the background, and notices when the camera goes away.
 */
class Camera(
    private val http: Http,
    private val catalog: Catalog,
    private val store: LocalStore,
    private val settings: () -> Settings,
    private val log: AppLog,
) {
    private val _state = MutableStateFlow(CamState(message = "Waiting for the camera"))
    val state: StateFlow<CamState> = _state.asStateFlow()

    // Limits concurrent requests: the camera's server stops answering when flooded.
    private val sem = Semaphore(2)
    private val rescan = Channel<Unit>(Channel.CONFLATED)
    private val work = Channel<Unit>(Channel.CONFLATED)
    private val poke = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var session: Session? = null
    private val details = ConcurrentHashMap.newKeySet<String>()

    // Thumbnails that failed in this session, so they aren't retried in a tight loop.
    private val thumbFailed = ConcurrentHashMap.newKeySet<String>()

    private fun setState(fn: (CamState) -> CamState) = _state.update(fn)

    fun requestRescan() {
        rescan.trySend(Unit)
    }

    /** Checks for the camera right away, e.g. after joining its Wi-Fi. */
    fun checkNow() {
        poke.trySend(Unit)
    }

    private fun wake() {
        work.trySend(Unit)
    }

    val connected: Boolean get() = session != null

    /**
     * Runs [block] with the camera session; it is cancelled when the camera
     * disconnects, which surfaces as [OfflineException].
     */
    suspend fun <T> inSession(block: suspend (Session) -> T): T {
        val s = session ?: throw OfflineException()
        try {
            return coroutineScope {
                val scopeJob = coroutineContext.job
                val h = s.job.invokeOnCompletion { scopeJob.cancel(CancellationException("camera disconnected")) }
                try {
                    block(s)
                } finally {
                    h.dispose()
                }
            }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            throw OfflineException(e)
        }
    }

    /** [inSession] holding one of the camera's request slots. */
    suspend fun <T> withCamera(block: suspend (Session) -> T): T = inSession { s -> sem.withPermit { block(s) } }

    /** The connection loop; returns when cancelled. */
    suspend fun run() = coroutineScope {
        catalog.awaitReady() // a scan merges into the saved catalog, so it must be loaded
        launch { backgroundWorker() }
        var misses = 0
        try {
            while (true) {
                val s = session
                when {
                    s == null -> {
                        val why = ArrayList<String>()
                        if (reachable(null, why)) {
                            lastUnreachable = ""
                            connect()
                        } else {
                            // Logged once per new reason, so a blocked or wrong network is visible in Activity.
                            val reason = why.joinToString("; ")
                            if (reason != lastUnreachable) {
                                lastUnreachable = reason
                                if (reason.isNotEmpty()) log.log("camera not reachable: $reason")
                            }
                            if (_state.value.phase != CamPhase.WAITING || _state.value.unreachable != reason) {
                                setState { CamState(message = "Waiting for the camera", unreachable = reason) }
                            }
                        }
                    }
                    !reachable(s.device.descUrl) -> if (++misses >= 3) {
                        disconnect("the camera went away")
                        misses = 0
                    }
                    else -> misses = 0
                }
                select {
                    rescan.onReceive { if (session != null) scan() }
                    poke.onReceive { }
                    onTimeout(3_000) { }
                }
            }
        } finally {
            disconnect("stopped")
        }
    }

    private var lastUnreachable = ""

    /** Whether the camera's media server accepts connections; failures are added to [why]. */
    private suspend fun reachable(descUrl: String?, why: MutableList<String>? = null): Boolean {
        val addrs = ArrayList<Pair<String, Int>>()
        val url = descUrl ?: settings().host.takeIf(::isUrl)
        if (url != null) {
            runCatching { URI(url) }.getOrNull()?.let { addrs += (it.host ?: "") to (if (it.port > 0) it.port else 80) }
        } else {
            cameraHosts(settings().host).mapTo(addrs) { it to DMS_PORT }
        }
        return addrs.any { (h, p) -> http.probe(h, p) { why?.add(it) } != null }
    }

    private suspend fun connect() {
        setState { CamState(phase = CamPhase.CONNECTING, message = "Connecting to the camera") }
        val dev = try {
            withTimeout(20_000) { discover(http, settings().host, settings().discoverTimeoutMs, log::log, log::debug) }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            setState { CamState(message = "Camera not found in time") }
            return
        } catch (e: Exception) {
            setState { CamState(message = e.message ?: "Camera not found") }
            return
        }
        var (model, firmware) = deviceInfo(http, dev)
        if (model.isEmpty()) model = dev.friendlyName
        val cdSvc = dev.service("ContentDirectory")!!
        thumbFailed.clear()
        session = Session(dev, ContentDirectory(http, cdSvc, log::debug), Job())
        val addr = runCatching { URI(dev.descUrl).host }.getOrNull() ?: ""
        setState { CamState(phase = CamPhase.CONNECTED, model = model, firmware = firmware, address = addr) }
        log.log("connected to $model at $addr")
        scan()
    }

    fun disconnect(reason: String) {
        val s = session ?: return
        session = null
        s.job.cancel()
        log.log("camera disconnected: $reason")
        setState { CamState(message = "Camera disconnected") }
    }

    /** Walks everything the camera lists and merges it into the catalog. */
    private suspend fun scan() {
        setState { it.copy(phase = CamPhase.SCANNING, message = "Reading the camera's contents", scanned = 0) }
        val items = ArrayList<DidlObject>()
        var last = System.currentTimeMillis()
        var error: Exception? = null
        try {
            inSession { s ->
                s.cd.walk("0") { obj ->
                    items += obj
                    if (System.currentTimeMillis() - last > 300) {
                        last = System.currentTimeMillis()
                        val n = items.size
                        setState { it.copy(scanned = n) }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
        if (error is OfflineException) return
        val added = catalog.merge(items, error == null)
        val n = items.size
        setState {
            it.copy(
                phase = CamPhase.CONNECTED, scanned = n, listed = n, lastScan = System.currentTimeMillis(),
                message = if (error != null) "Scan incomplete: ${error.message}" else "$n items listed",
            )
        }
        if (error != null) log.log("scan failed after $n items: ${error.message}")
        else log.log("scan finished: $n items listed by the camera, $added new")
        wake()
    }

    /**
     * Fetches missing thumbnails and requested shooting details while the
     * camera is connected. Thumbnails come first: they fill the grid.
     */
    private suspend fun backgroundWorker() {
        while (true) {
            select {
                work.onReceive { }
                onTimeout(10_000) { }
            }
            while (session != null) {
                val (key, n) = nextThumb()
                if (key != null) {
                    setState { it.copy(thumbsPending = n) }
                    try {
                        fetchThumb(key)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log.debug("thumbnail $key: ${e.message}")
                        thumbFailed += key
                    }
                    continue
                }
                setState { it.copy(thumbsPending = 0) }
                val (dkey, dn) = nextDetails()
                setState { it.copy(detailsPending = dn) }
                if (dkey == null) break
                try {
                    readDetails(dkey)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.debug("details $dkey: ${e.message}")
                    details -= dkey
                }
            }
        }
    }

    private fun nextThumb(): Pair<String?, Int> {
        var next: String? = null
        var n = 0
        for (p in catalog.list()) {
            if (p.onCamera && !p.thumb && p.key !in thumbFailed && resWithProfile(p.res, "JPEG_TN", "JPEG_SM") != null) {
                if (next == null) next = p.key
                n++
            }
        }
        return next to n
    }

    private fun nextDetails(): Pair<String?, Int> {
        details.removeIf { k -> catalog.get(k)?.exif != null || catalog.get(k) == null }
        return details.firstOrNull() to details.size
    }

    /** Asks the background worker to read the shooting details of [keys]. */
    fun queueDetails(keys: Collection<String>): Int {
        var n = 0
        for (k in keys) {
            val p = catalog.get(k) ?: continue
            if (p.exif == null && p.kind == "photo" && (p.isSaved || p.onCamera) && details.add(k)) n++
        }
        wake()
        return n
    }

    private suspend fun fetchSmall(url: String, limit: Int): ByteArray =
        withCamera { withTimeout(60_000) { http.get(url, limit) } }

    suspend fun fetchThumb(key: String) {
        val p = catalog.get(key) ?: throw IOException("unknown photo")
        val r = resWithProfile(p.res, "JPEG_TN", "JPEG_SM") ?: throw IOException("the camera offers no thumbnail")
        val data = fetchSmall(r.url, 4 shl 20)
        writeFileAtomic(catalog.thumbFile(key), data)
        catalog.update(key) { it.copy(thumb = true) }
    }

    /**
     * A screen-sized image for the viewer: the camera's large JPEG, cached on
     * disk. Null if there is none and the camera can't provide one now.
     */
    suspend fun preview(key: String): File? {
        val f = catalog.previewFile(key)
        if (f.isFile) return f
        val p = catalog.get(key) ?: return null
        if (!p.onCamera || session == null) return null
        val r = resWithProfile(p.res, "JPEG_LRG", "JPEG_MED", "JPEG_SM") ?: return null
        return try {
            writeFileAtomic(f, fetchSmall(r.url, 32 shl 20))
            catalog.update(key) { it.copy(preview = true) }
            f
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.debug("preview $key: ${e.message}")
            null
        }
    }

    /**
     * Parses the EXIF of a photo: from the saved original if there is one,
     * otherwise from the first part of the original on the camera.
     */
    suspend fun readDetails(key: String): Exif {
        val p = catalog.get(key) ?: throw IOException("unknown photo")
        p.exif?.let { return it }
        val ex = try {
            if (p.isSaved) {
                store.open(p.local)?.use { readJpegExif(it) } ?: throw IOException("the saved file is gone")
            } else exifFromCamera(p)
        } catch (_: NoExifException) {
            Exif() // remember that there is nothing to read
        }
        catalog.update(key) { it.copy(exif = ex) }
        return ex
    }

    private suspend fun exifFromCamera(p: Photo): Exif {
        val r = originalRes(p.res)
        if (r == null || !p.onCamera) throw IOException("no original on the camera")
        if (r.mimeType != "image/jpeg") throw NoExifException()
        return withCamera {
            // Closing the connection after the header segments drops the rest of the file.
            http.stream(r.url) { _, body -> readJpegExif(LimitedInputStream(body, 1 shl 20)) }
        }
    }

    /** Tells the camera the transfer is finished, as Imaging Edge Mobile does. */
    suspend fun finishTransfer() {
        inSession { s ->
            val push = PushList.load(http, s.device, log::debug) ?: throw IOException("The camera has no transfer service")
            withTimeoutOrNull(15_000) { push.call("X_TransferEnd", "0") } ?: throw IOException("The camera didn't answer")
        }
        log.log("told the camera the transfer is complete")
    }
}

class LimitedInputStream(input: InputStream, private var left: Long) : FilterInputStream(input) {
    override fun read(): Int {
        if (left <= 0) return -1
        val b = super.read()
        if (b >= 0) left--
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0) return -1
        val n = super.read(b, off, minOf(len.toLong(), left).toInt())
        if (n > 0) left -= n
        return n
    }
}
