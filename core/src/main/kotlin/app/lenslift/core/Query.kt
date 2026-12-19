package app.lenslift.core

import kotlinx.coroutines.CancellationException
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

enum class View(val label: String) {
    ALL("All"),
    CAMERA("On camera"),
    LOCAL("Saved"),
    REMOTE("Not saved"),
    FAVORITES("Favorites"),
    HIDDEN("Hidden"),
}

enum class Kind(val label: String, val value: String?) {
    ALL("Everything", null),
    PHOTO("Photos", "photo"),
    VIDEO("Videos", "video"),
}

enum class Sort(val label: String) { NEWEST("Newest first"), OLDEST("Oldest first"), NAME("By name"), SIZE("Largest first") }

/** What the library shows: the web portal's sidebar filters and search box. */
data class Filter(
    val query: String = "",
    val view: View = View.ALL,
    val kind: Kind = Kind.ALL,
    val day: String? = null,
    val from: String = "",
    val to: String = "",
    val tag: String? = null,
    val lens: String? = null,
) {
    val tokens: List<String> get() = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val isDefault: Boolean get() = this == Filter()
}

/** Which filter a count should ignore, so it shows what picking that value would give. */
enum class Facet { VIEW, KIND, DAY, TAG, LENS }

/** Search text for a photo: names, day, tags, lens and settings like iso800, 35mm, f2.8. */
fun haystack(p: Photo): String {
    val e = p.exif ?: Exif()
    val parts = mutableListOf(p.title, p.name, p.day, p.kind, e.lens, e.model, e.make, e.exposure)
    parts += p.tags
    if (e.iso > 0) parts += "iso${e.iso}"
    if (e.fnumber > 0) parts += listOf("f${fmtNum(e.fnumber)}", "f/${fmtNum(e.fnumber)}")
    if (e.focal > 0) parts += "${e.focal.roundToInt()}mm"
    if (e.focal35 > 0) parts += "${e.focal35}mm"
    if (p.favorite) parts += "favorite"
    if (p.isSaved) parts += "downloaded saved"
    if (p.onCamera) parts += "camera"
    if (p.hidden) parts += "hidden"
    return parts.filter { it.isNotEmpty() }.joinToString(" ").lowercase()
}

/** 2.8 → "2.8", 8.0 → "8". */
fun fmtNum(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else v.toString()

fun Photo.matches(f: Filter, tokens: List<String> = f.tokens, ignore: Facet? = null, hay: String? = null): Boolean {
    if (ignore != Facet.VIEW) {
        if (f.view == View.HIDDEN) {
            if (!hidden) return false
        } else if (hidden) return false
        when (f.view) {
            View.CAMERA -> if (!onCamera) return false
            View.LOCAL -> if (!isSaved) return false
            View.REMOTE -> if (isSaved || !onCamera) return false
            View.FAVORITES -> if (!favorite) return false
            else -> {}
        }
    }
    if (ignore != Facet.KIND && f.kind.value != null && kind != f.kind.value) return false
    if (ignore != Facet.DAY && f.day != null && day != f.day) return false
    if (f.from.isNotEmpty() && (day.isEmpty() || day < f.from)) return false
    if (f.to.isNotEmpty() && (day.isEmpty() || day > f.to)) return false
    if (ignore != Facet.TAG && f.tag != null && f.tag !in tags) return false
    if (ignore != Facet.LENS && f.lens != null && (exif?.lens ?: "") != f.lens) return false
    if (tokens.isNotEmpty()) {
        val h = hay ?: haystack(this)
        if (tokens.any { it !in h }) return false
    }
    return true
}

private val natural = Comparator<String> { a, b -> compareNatural(a, b) }

/** Compares strings with embedded numbers by value: DSC2 < DSC10. */
fun compareNatural(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ei = i
            while (ei < a.length && a[ei].isDigit()) ei++
            var ej = j
            while (ej < b.length && b[ej].isDigit()) ej++
            val na = a.substring(i, ei).trimStart('0')
            val nb = b.substring(j, ej).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ei
            j = ej
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

fun comparatorFor(sort: Sort): Comparator<Photo> = when (sort) {
    Sort.OLDEST -> compareBy<Photo> { it.taken }.thenBy(natural) { it.displayName }
    Sort.NAME -> compareBy(natural) { it.displayName }
    Sort.SIZE -> compareByDescending { it.size }
    Sort.NEWEST -> compareByDescending<Photo> { it.taken }.thenByDescending(natural) { it.displayName }
}

data class Count(val value: String, val count: Int)

/** The filtered, sorted library with the counts the filter panel shows. */
data class LibraryView(
    val shown: List<Photo>,
    val viewCounts: Map<View, Int>,
    val kindCounts: Map<Kind, Int>,
    val days: List<Count>,
    val tags: List<Count>,
    val lenses: List<Count>,
    val allTags: List<String>,
    val total: Int,
) {
    companion object {
        val EMPTY = LibraryView(emptyList(), emptyMap(), emptyMap(), emptyList(), emptyList(), emptyList(), emptyList(), 0)
    }
}

fun buildLibraryView(photos: Collection<Photo>, f: Filter, sort: Sort): LibraryView {
    val tokens = f.tokens
    val hay = if (tokens.isEmpty()) emptyMap() else photos.associate { it.key to haystack(it) }
    fun Photo.m(ignore: Facet?) = matches(f, tokens, ignore, hay[key])

    val shown = photos.filter { it.m(null) }.sortedWith(comparatorFor(sort))

    val viewBase = photos.filter { it.m(Facet.VIEW) }
    val viewCounts = View.entries.associateWith { v -> viewBase.count { it.matches(f.copy(view = v), emptyList(), null) } }

    val kindBase = photos.filter { it.m(Facet.KIND) }
    val kindCounts = mapOf(
        Kind.ALL to kindBase.size,
        Kind.PHOTO to kindBase.count { it.kind == "photo" },
        Kind.VIDEO to kindBase.count { it.kind == "video" },
    )

    val days = photos.filter { it.m(Facet.DAY) }.groupingBy { it.day }.eachCount()
        .map { Count(it.key, it.value) }.sortedByDescending { it.value }

    val tagCounts = HashMap<String, Int>()
    photos.filter { it.m(Facet.TAG) }.forEach { p -> p.tags.forEach { tagCounts.merge(it, 1, Int::plus) } }
    val allTags = photos.flatMap { it.tags }.distinct().sortedBy { it.lowercase() }
    val tags = allTags.map { Count(it, tagCounts[it] ?: 0) }

    val lenses = photos.filter { it.m(Facet.LENS) }.mapNotNull { it.exif?.lens?.takeIf(String::isNotEmpty) }
        .groupingBy { it }.eachCount().map { Count(it.key, it.value) }.sortedByDescending { it.count }

    return LibraryView(shown, viewCounts, kindCounts, days, tags, lenses, allTags, photos.size)
}

// ---------------------------------------------------------------- ZIP export

/**
 * Writes the originals of [photos] to a ZIP: saved ones from the device,
 * others streamed from the camera. Files that can't be added are listed in
 * MISSING.txt. Returns how many files were added.
 */
suspend fun exportZip(
    photos: List<Photo>,
    out: OutputStream,
    store: LocalStore,
    camera: Camera,
    http: Http,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): Int {
    val zip = ZipOutputStream(out)
    val problems = ArrayList<String>()
    val used = HashSet<String>()
    var added = 0
    for ((i, p) in photos.withIndex()) {
        onProgress(i, photos.size)
        var entry = if (p.day.isEmpty()) p.name else "${p.day}/${p.name}"
        if (!used.add(entry)) {
            val dot = entry.lastIndexOf('.')
            entry = if (dot > 0) entry.substring(0, dot) + "_" + p.key.take(6) + entry.substring(dot) else entry + "_" + p.key.take(6)
            used += entry
        }
        try {
            val writeEntry: (java.io.InputStream) -> Unit = { input ->
                // JPEGs and videos don't compress: deflating would only burn battery.
                val e = ZipEntry(entry).apply {
                    method = ZipEntry.DEFLATED
                    time = if (p.taken > 0) p.taken else Instant.now().toEpochMilli()
                }
                zip.setLevel(0)
                zip.putNextEntry(e)
                input.copyTo(zip, 64 * 1024)
                zip.closeEntry()
            }
            if (p.isSaved) {
                val input = store.open(p.local) ?: throw java.io.IOException("the saved file is gone")
                input.use(writeEntry)
            } else {
                val r = originalRes(p.res)
                if (r == null || !p.onCamera) throw java.io.IOException("not available from the camera")
                camera.withCamera { http.stream(r.url) { _, body -> writeEntry(body) } }
            }
            added++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problems += "${p.name}: ${e.message}"
        }
    }
    if (problems.isNotEmpty()) {
        zip.putNextEntry(ZipEntry("MISSING.txt"))
        zip.write("These files could not be added:\n\n${problems.joinToString("\n")}\n".toByteArray())
        zip.closeEntry()
    }
    zip.finish()
    onProgress(photos.size, photos.size)
    return added
}
