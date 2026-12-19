package app.lenslift.core

import java.net.URI
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

private val mimeExt = mapOf(
    "image/jpeg" to ".JPG",
    "image/x-sony-arw" to ".ARW",
    "image/heif" to ".HIF",
    "image/heic" to ".HEIC",
    "video/mp4" to ".MP4",
    "video/quicktime" to ".MOV",
)

private fun urlBaseName(url: String): String {
    val path = try {
        URI(url.trim()).rawPath ?: ""
    } catch (_: Exception) {
        url.substringBefore('?')
    }
    return path.trimEnd('/').substringAfterLast('/')
}

private fun extension(name: String): String {
    val i = name.lastIndexOf('.')
    return if (i > 0) name.substring(i) else ""
}

/**
 * The file name for an item: its title (the camera's file name, e.g.
 * DSC01234.JPG), falling back to the URL's last path element.
 */
fun fileNameFor(obj: DidlObject, r: Res): String {
    val urlBase = sanitize(urlBaseName(r.url))
    var name = sanitize(obj.title.trim().replace('\\', '/').trimEnd('/').substringAfterLast('/'))
    if (name.isEmpty()) name = urlBase
    if (name.isEmpty()) name = "item_" + sanitize(obj.id)
    if (extension(name).isEmpty()) {
        val ext = extension(urlBase).ifEmpty { mimeExt[r.mimeType] ?: "" }
        name += ext
    }
    return name
}

fun sanitize(s: String): String {
    val out = buildString {
        for (c in s) append(if (c.code < 32 || c in "/\\:*?\"<>|") '_' else c)
    }
    return if (out == "." || out == "..") "" else out
}

/** A parsed DIDL date: the instant and the calendar day it fell on for the camera. */
data class DidlDate(val epochMillis: Long, val day: String)

fun parseDidlDate(s: String, zone: ZoneId = ZoneId.systemDefault()): DidlDate? {
    val t = s.trim()
    if (t.isEmpty()) return null
    runCatching { OffsetDateTime.parse(t) }.getOrNull()?.let {
        return DidlDate(it.toInstant().toEpochMilli(), it.toLocalDate().toString())
    }
    runCatching { LocalDateTime.parse(t) }.getOrNull()?.let {
        return DidlDate(it.atZone(zone).toInstant().toEpochMilli(), it.toLocalDate().toString())
    }
    runCatching { LocalDate.parse(t) }.getOrNull()?.let {
        return DidlDate(it.atStartOfDay(zone).toInstant().toEpochMilli(), it.toString())
    }
    return null
}

/**
 * Identifies a photo across camera sessions, in which object IDs may change:
 * the camera's file name and capture time are stable.
 */
fun photoKey(title: String, date: String): String {
    val h = MessageDigest.getInstance("SHA-1").digest((title.trim() + "|" + date.trim()).toByteArray())
    return h.take(6).joinToString("") { "%02x".format(it) }
}

fun classify(upnpClass: String): String = when {
    "videoItem" in upnpClass -> "video"
    "imageItem" in upnpClass -> "photo"
    else -> "other"
}

/** Adds and removes tags, keeping them trimmed, unique and sorted. */
fun editTags(tags: List<String>, add: List<String>, remove: List<String>): List<String> {
    val set = LinkedHashSet(tags)
    for (t in add) {
        val v = t.trim()
        if (v.isNotEmpty() && v.length <= 64) set += v
    }
    for (t in remove) set -= t.trim()
    return set.sortedBy { it.lowercase() }
}

fun humanBytes(n: Long): String {
    if (n <= 0) return "—"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = n.toDouble()
    var i = 0
    while (v >= 1024 && i < units.size - 1) {
        v /= 1024; i++
    }
    return if (v >= 100 || i == 0) "${v.toLong()} ${units[i]}" else "%.1f %s".format(v, units[i])
}

fun humanDuration(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0) return ""
    if (seconds < 60) return "${kotlin.math.ceil(seconds).toInt()}s"
    val m = (seconds / 60).toInt()
    if (m < 60) return "${m}m ${(seconds % 60).toInt()}s"
    return "${m / 60}h ${m % 60}m"
}

// ---------------------------------------------------------------- resources

/**
 * Orders DLNA image profiles; a resource without a profile is usually the
 * untouched original, so it ranks highest.
 */
private fun profileRank(pn: String): Int = when {
    pn.isEmpty() -> 5
    pn.endsWith("_LRG") -> 4
    pn.endsWith("_MED") -> 3
    pn.endsWith("_SM") -> 2
    pn.endsWith("_TN") -> 1
    else -> 3
}

private fun betterRes(a: Res, b: Res): Boolean {
    if (a.pixels != b.pixels) return a.pixels > b.pixels
    if (a.bytes != b.bytes) return a.bytes > b.bytes
    return profileRank(a.profile) > profileRank(b.profile)
}

/**
 * The largest resource of an item: the camera usually offers the image in
 * several sizes (original/large, small, thumbnail).
 */
fun bestRes(res: List<Res>): Res? {
    var best: Res? = null
    for (r0 in res) {
        val r = r0.copy(url = r0.url.trim())
        if (r.url.isEmpty()) continue
        if (best == null || betterRes(r, best)) best = r
    }
    return best
}

/**
 * The item's original file: the resource without a DLNA profile (ORG_… on
 * Sony cameras), as opposed to the resized JPEG_LRG/SM/TN versions.
 */
fun originalRes(res: List<Res>): Res? {
    var orig = res.filter { it.url.isNotBlank() && it.profile.isEmpty() }
    if (orig.isEmpty()) orig = res.filter { it.url.isNotBlank() && urlBaseName(it.url).startsWith("ORG_") }
    return bestRes(orig)
}

/** The first resource with one of the DLNA profiles, in order of preference. */
fun resWithProfile(res: List<Res>, vararg profiles: String): Res? {
    for (want in profiles) {
        for (r in res) {
            if (r.url.isNotBlank() && r.profile == want) return r.copy(url = r.url.trim())
        }
    }
    return null
}
