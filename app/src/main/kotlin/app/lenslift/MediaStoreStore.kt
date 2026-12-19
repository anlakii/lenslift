package app.lenslift

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import app.lenslift.core.LocalRef
import app.lenslift.core.LocalSnapshot
import app.lenslift.core.LocalStore
import app.lenslift.core.Photo
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Saves originals with MediaStore, so they appear in the gallery:
 * photos in Pictures/Lenslift/<day>/, videos in Movies/Lenslift/<day>/,
 * anything else in Download/Lenslift/<day>/.
 */
class MediaStoreStore(context: Context) : LocalStore {
    private val resolver: ContentResolver = context.contentResolver

    private enum class Area(val dir: String, val collection: Uri) {
        PICTURES(Environment.DIRECTORY_PICTURES, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)),
        MOVIES(Environment.DIRECTORY_MOVIES, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)),
        DOWNLOADS(Environment.DIRECTORY_DOWNLOADS, MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)),
    }

    private fun areaFor(mime: String) = when {
        mime.startsWith("image/") -> Area.PICTURES
        mime.startsWith("video/") -> Area.MOVIES
        else -> Area.DOWNLOADS
    }

    private fun relDir(area: Area, day: String) = "${area.dir}/$FOLDER/${day.ifEmpty { "undated" }}/"

    private data class Saved(val uri: String, val path: String, val size: Long)

    override fun snapshot(): LocalSnapshot {
        val byPath = HashMap<String, Saved>()
        for (area in Area.entries) {
            val proj = arrayOf(
                MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
            )
            try {
                resolver.query(
                    area.collection, proj,
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0",
                    arrayOf("${area.dir}/$FOLDER/%"), null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val uri = Uri.withAppendedPath(area.collection, c.getLong(0).toString()).toString()
                        val path = (c.getString(1) ?: "") + (c.getString(2) ?: "")
                        byPath[path] = Saved(uri, path, c.getLong(3))
                    }
                }
            } catch (_: Exception) {
            }
        }
        val uris = byPath.values.associateBy { it.uri }
        return object : LocalSnapshot {
            override fun exists(uri: String) = uri in uris

            override fun find(day: String, name: String, size: Long): LocalRef? {
                for (area in Area.entries) {
                    val s = byPath[relDir(area, day) + name] ?: continue
                    if (size <= 0 || s.size == size) return LocalRef(s.uri, s.path)
                }
                return null
            }
        }
    }

    override fun save(p: Photo, mime: String, write: (OutputStream) -> Long): LocalRef {
        val type = mime.ifEmpty { guessMime(p.name) }
        val area = areaFor(type)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, p.name)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relDir(area, p.day))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (p.taken > 0 && area != Area.DOWNLOADS) put(MediaStore.MediaColumns.DATE_TAKEN, p.taken)
        }
        val uri = resolver.insert(area.collection, values) ?: throw IOException("Couldn't create ${p.name} in ${area.dir}")
        try {
            val out = resolver.openOutputStream(uri, "w") ?: throw IOException("Couldn't write ${p.name}")
            out.use { write(it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        // MediaStore renames on a name clash, e.g. "DSC01234 (1).JPG".
        var display = relDir(area, p.day) + p.name
        runCatching {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) display = (c.getString(0) ?: "") + (c.getString(1) ?: "")
            }
        }
        return LocalRef(uri.toString(), display)
    }

    override fun open(uri: String): InputStream? = runCatching { resolver.openInputStream(Uri.parse(uri)) }.getOrNull()

    override fun delete(uri: String): Boolean = try {
        resolver.delete(Uri.parse(uri), null, null)
        true
    } catch (_: SecurityException) {
        false // not ours any more (e.g. after reinstalling): needs the user's consent
    }

    companion object {
        const val FOLDER = "Lenslift"

        fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "arw" -> "image/x-sony-arw"
            "hif", "heif" -> "image/heif"
            "heic" -> "image/heic"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            else -> "application/octet-stream"
        }
    }
}
