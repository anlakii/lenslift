package app.lenslift.core

import kotlinx.serialization.Serializable

/** One version of an item, as listed in a DIDL-Lite `<res>` element. */
@Serializable
data class Res(
    val protocolInfo: String = "",
    val size: String = "",
    val resolution: String = "",
    val url: String = "",
) {
    /** The third field of protocolInfo, e.g. "image/jpeg". */
    val mimeType: String get() = protocolInfo.split(":").getOrNull(2) ?: ""

    /** The DLNA profile name, e.g. JPEG_LRG or JPEG_TN; empty for the original. */
    val profile: String
        get() {
            for (p in protocolInfo.split(";")) {
                val i = p.indexOf("DLNA.ORG_PN=")
                if (i >= 0) return p.substring(i + "DLNA.ORG_PN=".length)
            }
            return ""
        }

    val bytes: Long get() = size.trim().toLongOrNull() ?: 0

    val pixels: Long
        get() {
            val parts = resolution.lowercase().split("x")
            if (parts.size != 2) return 0
            val w = parts[0].trim().toLongOrNull() ?: 0
            val h = parts[1].trim().toLongOrNull() ?: 0
            return w * h
        }
}

/** A DIDL-Lite container or item. */
data class DidlObject(
    val id: String = "",
    val parentId: String = "",
    val childCount: String = "",
    val title: String = "",
    val upnpClass: String = "",
    val date: String = "",
    val res: List<Res> = emptyList(),
)

/** Shooting details read from the start of a JPEG original. */
@Serializable
data class Exif(
    val make: String = "",
    val model: String = "",
    val lens: String = "",
    val taken: String = "",
    val exposure: String = "",
    val fnumber: Double = 0.0,
    val iso: Int = 0,
    val focal: Double = 0.0,
    val focal35: Int = 0,
    val bias: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val hasGps: Boolean = false,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
) {
    /** True for the marker stored when a file has no EXIF at all. */
    val isEmpty: Boolean get() = this == Exif()
}

/**
 * One item the camera has listed, plus what the app knows about it locally.
 * [objectId] and [res] are only valid within one camera session; everything
 * else survives disconnects and restarts.
 */
@Serializable
data class Photo(
    val key: String,
    val title: String = "",
    /** File name used when saving. */
    val name: String = "",
    /** Capture time in epoch milliseconds; 0 when unknown. */
    val taken: Long = 0,
    /** Capture day as yyyy-MM-dd in the camera's local time; empty when unknown. */
    val day: String = "",
    /** photo, video or other. */
    val kind: String = "other",
    val mime: String = "",
    val size: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val hasOriginal: Boolean = false,
    val onCamera: Boolean = false,
    val firstSeen: Long = 0,
    val lastSeen: Long = 0,
    val favorite: Boolean = false,
    val hidden: Boolean = false,
    val tags: List<String> = emptyList(),
    /** Where the saved original is (a content:// URI on Android, a path in tests); empty if not saved. */
    val local: String = "",
    /** Human-readable location of the saved original, e.g. Pictures/Lenslift/2026-12-01/DSC01234.JPG. */
    val localName: String = "",
    val thumb: Boolean = false,
    val preview: Boolean = false,
    val exif: Exif? = null,
    val objectId: String = "",
    val res: List<Res> = emptyList(),
) {
    val isSaved: Boolean get() = local.isNotEmpty()
    val displayName: String get() = name.ifEmpty { title.ifEmpty { key } }
}

enum class CamPhase { WAITING, CONNECTING, SCANNING, CONNECTED }

/** What the app shows about the camera connection. */
data class CamState(
    val phase: CamPhase = CamPhase.WAITING,
    val message: String = "",
    val model: String = "",
    val firmware: String = "",
    val address: String = "",
    val scanned: Int = 0,
    val listed: Int = 0,
    val lastScan: Long = 0,
    val thumbsPending: Int = 0,
    val detailsPending: Int = 0,
    /** Why the camera can't be reached while waiting, e.g. "192.168.122.1:64321: connect timed out". */
    val unreachable: String = "",
) {
    /** Connected or scanning: the camera answers requests. */
    val online: Boolean get() = phase == CamPhase.CONNECTED || phase == CamPhase.SCANNING
}

enum class JobState { QUEUED, RUNNING, DONE, FAILED, CANCELED }

/** One original being saved from the camera. */
data class Job(
    val id: Int,
    val key: String,
    val title: String,
    val state: JobState = JobState.QUEUED,
    val bytes: Long = 0,
    val total: Long = 0,
    /** Bytes per second. */
    val speed: Double = 0.0,
    val error: String = "",
    val resized: Boolean = false,
    val created: Long = 0,
    val started: Long = 0,
    val finished: Long = 0,
) {
    val active: Boolean get() = state == JobState.QUEUED || state == JobState.RUNNING
}

data class LogLine(val time: Long, val text: String)
