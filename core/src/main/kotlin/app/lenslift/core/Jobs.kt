package app.lenslift.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Saves originals one at a time: the camera's Wi-Fi is the bottleneck, so
 * parallel transfers only add load on its server.
 */
class JobQueue(
    private val http: Http,
    private val catalog: Catalog,
    private val camera: Camera,
    private val store: LocalStore,
    private val settings: () -> Settings,
    private val log: AppLog,
) {
    private val _jobs = MutableStateFlow<List<Job>>(emptyList())
    val jobs: StateFlow<List<Job>> = _jobs.asStateFlow()
    private val lock = Any()
    private var nextId = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val running = ConcurrentHashMap<Int, kotlinx.coroutines.Job>()
    private val userCanceled = ConcurrentHashMap.newKeySet<Int>()

    private fun edit(id: Int, fn: (Job) -> Job) = synchronized(lock) {
        _jobs.value = _jobs.value.map { if (it.id == id) fn(it) else it }
    }

    private fun get(id: Int) = _jobs.value.firstOrNull { it.id == id }

    /** Adds downloads for [keys], skipping photos already saved or queued. Returns how many were added. */
    fun enqueue(keys: Collection<String>): Int {
        var added = 0
        synchronized(lock) {
            val busy = _jobs.value.filter { it.active }.mapTo(HashSet()) { it.key }
            val list = _jobs.value.toMutableList()
            for (k in keys) {
                val p = catalog.get(k) ?: continue
                if (k in busy || p.isSaved) continue
                busy += k
                list += Job(id = ++nextId, key = k, title = p.displayName, total = p.size, created = System.currentTimeMillis())
                added++
            }
            _jobs.value = list
        }
        wake.trySend(Unit)
        return added
    }

    fun cancel(id: Int): Boolean {
        val j = get(id) ?: return false
        if (!j.active) return false
        val running = running[id]
        if (running != null) {
            userCanceled += id
            running.cancel() // the worker marks it canceled
        } else {
            edit(id) { it.copy(state = JobState.CANCELED, finished = System.currentTimeMillis()) }
        }
        return true
    }

    fun cancelAll(): Int = _jobs.value.filter { it.active }.count { cancel(it.id) }

    fun retry(id: Int): Boolean {
        val j = get(id) ?: return false
        if (j.active || j.state == JobState.DONE) return false
        edit(id) { it.copy(state = JobState.QUEUED, error = "", bytes = 0, speed = 0.0, started = 0, finished = 0) }
        wake.trySend(Unit)
        return true
    }

    fun retryFailed(): Int = _jobs.value.filter { it.state == JobState.FAILED }.count { retry(it.id) }

    /** Drops jobs that are no longer queued or running. */
    fun clearFinished() = synchronized(lock) { _jobs.value = _jobs.value.filter { it.active } }

    private fun takeNext(): Job? = synchronized(lock) {
        val j = _jobs.value.firstOrNull { it.state == JobState.QUEUED } ?: return null
        val r = j.copy(state = JobState.RUNNING, started = System.currentTimeMillis())
        _jobs.value = _jobs.value.map { if (it.id == j.id) r else it }
        r
    }

    /** Runs queued jobs while the camera is connected; returns when cancelled. */
    suspend fun worker() = coroutineScope {
        catalog.awaitReady()
        while (true) {
            if (camera.connected) {
                val j = takeNext()
                if (j != null) {
                    var err: Throwable? = null
                    val child = launch {
                        try {
                            runJob(j)
                        } catch (e: Throwable) {
                            err = e
                        }
                    }
                    running[j.id] = child
                    child.join()
                    running.remove(j.id)
                    finish(j.id, err ?: if (j.id in userCanceled) CancellationException() else null)
                    continue
                }
            }
            select {
                wake.onReceive { }
                onTimeout(2_000) { }
            }
        }
    }

    private fun finish(id: Int, err: Throwable?) {
        val canceled = userCanceled.remove(id)
        val now = System.currentTimeMillis()
        val title = get(id)?.title ?: ""
        edit(id) {
            when {
                err == null -> it.copy(state = JobState.DONE, finished = now, bytes = maxOf(it.bytes, it.total))
                canceled -> it.copy(state = JobState.CANCELED, finished = now)
                // The camera went away mid-transfer: try again when it's back.
                err is OfflineException || !camera.connected -> it.copy(state = JobState.QUEUED, bytes = 0, speed = 0.0, finished = 0)
                else -> it.copy(state = JobState.FAILED, error = err.message ?: err.toString(), finished = now)
            }
        }
        if (err != null && !canceled) log.log("download $title: ${err.message}")
    }

    private suspend fun runJob(j: Job) {
        val p = catalog.get(j.key) ?: throw IOException("photo no longer in the catalog")
        if (!p.onCamera) throw IOException("the camera doesn't list this photo any more; rescan or reconnect the camera")
        var resized = false
        val r = originalRes(p.res) ?: run {
            if (!settings().allowResized) {
                throw IOException("The camera offers no original size; set MENU → Network → Send to Smartphone Func. → Sending Target Size → Original")
            }
            resized = true
            edit(j.id) { it.copy(resized = true) }
            bestRes(p.res) ?: throw IOException("the camera offers no file for this photo")
        }
        val (ref, n) = camera.withCamera { fetchWithRetry(j.id, p, r) }
        var ex: Exif? = null
        if (p.exif == null && r.mimeType == "image/jpeg") {
            ex = runCatching { store.open(ref.uri)?.use { readJpegExif(it) } }.getOrNull()
        }
        catalog.update(j.key) {
            it.copy(local = ref.uri, localName = ref.display, size = if (resized) it.size else n, exif = it.exif ?: ex)
        }
        log.log("saved ${ref.display} (${humanBytes(n)})")
    }

    private suspend fun fetchWithRetry(id: Int, p: Photo, r: Res): Pair<LocalRef, Long> {
        var last: Exception? = null
        for (attempt in 1..3) {
            try {
                return http.stream(r.url) { conn, body ->
                    val length = conn.contentLengthLong
                    edit(id) { it.copy(bytes = 0, total = if (length > 0) length else it.total) }
                    var n = 0L
                    val ref = store.save(p, r.mimeType.ifEmpty { p.mime }) { out ->
                        n = copyTracked(body, out, id)
                        if (length > 0 && n != length) throw IOException("short download: $n of $length bytes")
                        n
                    }
                    ref to n
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                log.debug("GET ${r.url} attempt $attempt: ${e.message}")
                if (!camera.connected) throw OfflineException(e)
                delay(attempt * 1000L)
            }
        }
        throw last!!
    }

    private fun copyTracked(input: InputStream, out: OutputStream, id: Int): Long {
        val buf = ByteArray(64 * 1024)
        val start = System.currentTimeMillis()
        var lastPublish = 0L
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
            val now = System.currentTimeMillis()
            if (now - lastPublish > 250) {
                lastPublish = now
                val secs = (now - start) / 1000.0
                // The first half second says little about the speed of the link.
                edit(id) { it.copy(bytes = total, speed = if (secs > 0.5) total / secs else it.speed) }
            }
        }
        edit(id) { it.copy(bytes = total) }
        return total
    }
}
