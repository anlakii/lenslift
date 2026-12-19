package app.lenslift.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** A saved original: where it is and how to show its location to people. */
data class LocalRef(val uri: String, val display: String)

/**
 * Where originals are saved: MediaStore on Android (so they show up in the
 * gallery), a folder in tests.
 */
interface LocalStore {
    /** A snapshot of the saved originals, to match photos to files. */
    fun snapshot(): LocalSnapshot

    /**
     * Saves an original. [write] streams the content and returns the number of
     * bytes written; a failure must leave nothing behind.
     */
    fun save(p: Photo, mime: String, write: (OutputStream) -> Long): LocalRef

    fun open(uri: String): InputStream?

    /** Deletes a saved original; false if that needs the user's consent first. */
    fun delete(uri: String): Boolean
}

interface LocalSnapshot {
    fun exists(uri: String): Boolean

    /** A file already saved for this photo, e.g. by an earlier install's catalog. */
    fun find(day: String, name: String, size: Long): LocalRef?
}

/** A [LocalStore] in a plain folder: `<dir>/<day>/<name>`. */
class FolderStore(val dir: File) : LocalStore {
    override fun snapshot() = object : LocalSnapshot {
        override fun exists(uri: String) = File(uri).isFile
        override fun find(day: String, name: String, size: Long): LocalRef? {
            val f = File(File(dir, day.ifEmpty { "undated" }), name)
            return if (f.isFile && (size <= 0 || f.length() == size)) LocalRef(f.path, f.relativeTo(dir).path) else null
        }
    }

    override fun save(p: Photo, mime: String, write: (OutputStream) -> Long): LocalRef {
        val folder = File(dir, p.day.ifEmpty { "undated" }).apply { mkdirs() }
        var dest = File(folder, p.name)
        if (dest.exists()) dest = File(folder, dest.nameWithoutExtension + "_" + p.key.take(6) + "." + dest.extension)
        val tmp = File(folder, dest.name + ".part")
        try {
            tmp.outputStream().use { write(it) }
            if (!tmp.renameTo(dest)) throw java.io.IOException("cannot rename ${tmp.name}")
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
        if (p.taken > 0) dest.setLastModified(p.taken)
        return LocalRef(dest.path, dest.relativeTo(dir).path)
    }

    override fun open(uri: String): InputStream? = File(uri).takeIf { it.isFile }?.inputStream()
    override fun delete(uri: String): Boolean {
        val f = File(uri)
        f.delete()
        f.parentFile?.takeIf { it.list()?.isEmpty() == true }?.delete()
        return true
    }
}

/**
 * The app's photo database: one JSON file in [metaDir], next to cached
 * thumbnails and previews. Every change publishes a new immutable map.
 */
class Catalog(val metaDir: File, private val store: LocalStore, private val scope: CoroutineScope, private val log: (String) -> Unit = {}) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val _photos = MutableStateFlow<Map<String, Photo>>(emptyMap())
    val photos: StateFlow<Map<String, Photo>> = _photos.asStateFlow()
    private val lock = Any()

    val thumbDir = File(metaDir, "thumbs")
    val previewDir = File(metaDir, "previews")
    private val file = File(metaDir, "catalog.json")

    fun thumbFile(key: String) = File(thumbDir, "$key.jpg")
    fun previewFile(key: String) = File(previewDir, "$key.jpg")

    /** Loads the saved catalog and starts saving changes in the background. */
    @OptIn(FlowPreview::class)
    fun open() {
        thumbDir.mkdirs()
        previewDir.mkdirs()
        val loaded = if (file.isFile) {
            try {
                json.decodeFromString<List<Photo>>(file.readText())
            } catch (e: Exception) {
                log("catalog unreadable, starting fresh: ${e.message}")
                emptyList()
            }
        } else emptyList()
        val snap = store.snapshot()
        _photos.value = loaded.associate { p0 ->
            // The camera's state is unknown until it connects again.
            val p = p0.copy(
                onCamera = false,
                thumb = thumbFile(p0.key).isFile,
                preview = previewFile(p0.key).isFile,
            )
            p.key to checkLocal(p, snap)
        }
        scope.launch(Dispatchers.IO) {
            // At most once a second while it changes, like sony-cli's saver.
            photos.drop(1).sample(1000).collect { save() }
        }
    }

    /** Re-checks which saved originals still exist, e.g. after deleting in the gallery. */
    fun refreshLocal() {
        val snap = store.snapshot()
        synchronized(lock) {
            _photos.value = _photos.value.mapValues { (_, p) -> checkLocal(p, snap) }
        }
    }

    private fun checkLocal(p: Photo, snap: LocalSnapshot): Photo {
        if (p.local.isNotEmpty() && snap.exists(p.local)) return p
        if (p.name.isEmpty()) return p.copy(local = "", localName = "")
        val found = snap.find(p.day, p.name, p.size)
        return p.copy(local = found?.uri ?: "", localName = found?.display ?: "")
    }

    /**
     * Records the items of a camera scan. When the scan was complete, photos it
     * didn't list are marked as no longer on the camera. Returns how many are new.
     */
    fun merge(objs: List<DidlObject>, complete: Boolean): Int {
        val snap = store.snapshot()
        var added = 0
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val m = HashMap(_photos.value)
            val seen = HashSet<String>()
            for (obj in objs) {
                val key = photoKey(obj.title, obj.date)
                if (!seen.add(key)) continue
                var p = m[key] ?: Photo(key = key, firstSeen = now).also { added++ }
                val date = parseDidlDate(obj.date)
                val orig = originalRes(obj.res)
                val r = orig ?: bestRes(obj.res) ?: Res()
                var w = p.width
                var h = p.height
                if (orig != null) {
                    val parts = r.resolution.lowercase().split("x")
                    if (parts.size == 2) {
                        w = parts[0].trim().toIntOrNull() ?: 0
                        h = parts[1].trim().toIntOrNull() ?: 0
                    }
                }
                p = p.copy(
                    title = obj.title.trim(),
                    kind = classify(obj.upnpClass),
                    objectId = obj.id,
                    res = obj.res,
                    onCamera = true,
                    lastSeen = now,
                    taken = date?.epochMillis ?: p.taken,
                    day = date?.day ?: p.day,
                    hasOriginal = orig != null,
                    name = fileNameFor(obj, r),
                    mime = r.mimeType,
                    size = if (orig != null && r.bytes > 0) r.bytes else p.size,
                    width = w,
                    height = h,
                )
                m[key] = checkLocal(p, snap)
            }
            if (complete) {
                for ((k, p) in m) if (k !in seen && p.onCamera) m[k] = p.copy(onCamera = false)
            }
            _photos.value = m
        }
        return added
    }

    fun get(key: String): Photo? = _photos.value[key]

    /** All photos, newest first. */
    fun list(): List<Photo> = _photos.value.values.sortedWith(compareByDescending<Photo> { it.taken }.thenByDescending { it.title })

    /** Applies [fn] to the photo and returns the updated copy. */
    fun update(key: String, fn: (Photo) -> Photo): Photo? = synchronized(lock) {
        val p = _photos.value[key] ?: return null
        val u = fn(p)
        if (u != p) _photos.value = _photos.value + (key to u)
        u
    }

    fun updateAll(keys: Collection<String>, fn: (Photo) -> Photo): List<Photo> = synchronized(lock) {
        val m = HashMap(_photos.value)
        val out = keys.mapNotNull { k -> m[k]?.let(fn)?.also { m[k] = it } }
        _photos.value = m
        out
    }

    @Synchronized
    fun save() {
        val data = json.encodeToString(list())
        val tmp = File(metaDir, "catalog.json.tmp")
        try {
            tmp.writeText(data)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (e: Exception) {
            log("saving catalog: ${e.message}")
        }
    }
}

/** Writes [data] to [f] in one step, so readers never see a partly written file. */
fun writeFileAtomic(f: File, data: ByteArray) {
    val tmp = File.createTempFile(f.name, ".tmp", f.parentFile)
    try {
        tmp.writeBytes(data)
        if (!tmp.renameTo(f)) throw java.io.IOException("cannot replace ${f.name}")
    } catch (e: Throwable) {
        tmp.delete()
        throw e
    }
}
