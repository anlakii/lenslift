package app.lenslift.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException

/** Address and description paths used by Sony cameras in "Send to Smartphone" mode. */
const val DEFAULT_CAMERA_IP = "192.168.122.1"
const val DMS_PORT = 64321
val DESC_PATHS = listOf("/dd.xml", "/DmsDescPush.xml", "/DmsDesc.xml")

private const val SSDP_HOST = "239.255.255.250"
private const val ST_MEDIA_SERVER = "urn:schemas-upnp-org:device:MediaServer:1"

data class SsdpResponse(val from: String, val location: String, val st: String, val usn: String, val server: String)

fun isUrl(s: String) = s.startsWith("http://") || s.startsWith("https://")

/** The plain hosts to try when SSDP finds nothing. */
fun cameraHosts(host: String): List<String> =
    if (host.isNotEmpty() && !isUrl(host)) listOf(host, DEFAULT_CAMERA_IP).distinct() else listOf(DEFAULT_CAMERA_IP)

/** Device description URLs to try, best first. */
fun candidateLocations(host: String, found: List<SsdpResponse>): List<String> {
    val out = LinkedHashSet<String>()
    if (isUrl(host)) out += host
    found.mapTo(out) { it.location }
    for (h in cameraHosts(host)) for (p in DESC_PATHS) out += "http://$h:$DMS_PORT$p"
    out.remove("")
    return out.toList()
}

/**
 * Sends an M-SEARCH to the multicast group and, as a fallback for devices
 * that ignore multicast, directly to each of [unicastHosts].
 */
suspend fun ssdpSearch(transport: Transport, waitMs: Long, unicastHosts: List<String>, st: String = ST_MEDIA_SERVER): List<SsdpResponse> =
    withContext(Dispatchers.IO) {
        transport.multicast {
            transport.udpSocket().use { sock ->
                val mx = (waitMs / 1000).coerceIn(1, 5)
                val msg = "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_HOST:1900\r\nMAN: \"ssdp:discover\"\r\nMX: $mx\r\nST: $st\r\n\r\n".toByteArray()
                val targets = listOf(SSDP_HOST) + unicastHosts
                repeat(2) { // UDP is lossy; send everything twice
                    for (t in targets) {
                        try {
                            sock.send(DatagramPacket(msg, msg.size, InetAddress.getByName(t), 1900))
                        } catch (_: IOException) {
                        }
                    }
                }
                val deadline = System.currentTimeMillis() + waitMs
                val out = ArrayList<SsdpResponse>()
                val seen = HashSet<String>()
                val buf = ByteArray(8192)
                while (true) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0) break
                    sock.soTimeout = left.toInt().coerceAtLeast(1)
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    val r = parseSsdpResponse(pkt.address.hostAddress ?: "", String(pkt.data, 0, pkt.length)) ?: continue
                    if (seen.add("${r.from}|${r.usn}|${r.location}|${r.st}")) out += r
                }
                out
            }
        }
    }

fun parseSsdpResponse(from: String, raw: String): SsdpResponse? {
    val lines = raw.split("\r\n", "\n")
    if (lines.isEmpty() || !lines[0].startsWith("HTTP/")) return null
    val h = HashMap<String, String>()
    for (l in lines.drop(1)) {
        val i = l.indexOf(':')
        if (i > 0) h[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
    }
    return SsdpResponse(from, h["location"] ?: "", h["st"] ?: "", h["usn"] ?: "", h["server"] ?: "")
}

class CameraNotFoundException(message: String) : IOException(message)

/** Finds the camera's media server and loads its device description. */
suspend fun discover(http: Http, host: String, discoverTimeoutMs: Long, log: (String) -> Unit, debug: (String) -> Unit = {}): Device {
    var found = emptyList<SsdpResponse>()
    if (!isUrl(host)) {
        log("searching for the camera (SSDP)…")
        found = try {
            ssdpSearch(http.currentTransport(), discoverTimeoutMs, cameraHosts(host))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debug("ssdp: ${e.message}")
            emptyList()
        }
        for (r in found) debug("ssdp reply from ${r.from}: ${r.location} (${r.server})")
    }
    for (loc in candidateLocations(host, found)) {
        val dev = try {
            withTimeoutOrNull(10_000) { parseDevice(loc, http.get(loc)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debug("$loc: ${e.message}")
            null
        } ?: continue
        if (dev.service("ContentDirectory") == null) {
            debug("$loc has no ContentDirectory service")
            continue
        }
        // Other media servers (routers, NAS, TVs) answer SSDP too.
        if (loc != host && !dev.manufacturer.lowercase().contains("sony")) {
            debug("skipping ${dev.manufacturer} ${dev.modelName} at $loc: not a Sony camera")
            continue
        }
        log("found ${dev.manufacturer} ${dev.modelName}")
        return dev
    }
    throw CameraNotFoundException("Camera not found: make sure the phone is on the camera's Wi-Fi and the camera shows the Send to Smartphone screen")
}

private val reModelName = Regex("<X_ModelName>([^<]+)<")
private val reFirmware = Regex("<X_FirmwareVersion>([^<]+)<")

/** The model and firmware from Sony's DigitalImaging service description, if any. */
suspend fun deviceInfo(http: Http, dev: Device): Pair<String, String> {
    val svc = dev.service("DigitalImaging") ?: return "" to ""
    if (svc.scpdUrl.isEmpty()) return "" to ""
    val body = try {
        withTimeoutOrNull(5_000) { String(http.get(svc.scpdUrl)) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } ?: return "" to ""
    return (reModelName.find(body)?.groupValues?.get(1) ?: "") to (reFirmware.find(body)?.groupValues?.get(1) ?: "")
}

// ---------------------------------------------------------------- ContentDirectory

data class BrowsePage(val didl: Didl, val returned: Int, val total: Int)

class ContentDirectory(private val http: Http, private val svc: Service, private val debug: (String) -> Unit = {}) {

    /**
     * One Browse request, retried since the camera's server occasionally
     * fails a request right after connecting.
     */
    suspend fun browse(objectId: String, flag: String, start: Int, count: Int): BrowsePage {
        val args = listOf(
            "ObjectID" to objectId,
            "BrowseFlag" to flag,
            "Filter" to "*",
            "StartingIndex" to start.toString(),
            "RequestedCount" to count.toString(),
            "SortCriteria" to "",
        )
        var last: Exception? = null
        for (attempt in 1..4) {
            try {
                val f = http.soap(svc.controlUrl, svc.serviceType, "Browse", args)
                val didl = try {
                    parseDidl(f["Result"] ?: "")
                } catch (e: Exception) {
                    throw IOException("parsing DIDL for \"$objectId\": ${e.message}")
                }
                return BrowsePage(
                    didl,
                    f["NumberReturned"]?.trim()?.toIntOrNull() ?: 0,
                    f["TotalMatches"]?.trim()?.toIntOrNull() ?: 0,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                debug("Browse \"$objectId\" attempt $attempt: ${e.message}")
                delay(attempt * 700L)
            }
        }
        throw last!!
    }

    /** All direct children of a container, following pagination. */
    suspend fun children(objectId: String): Didl {
        val pageSize = 100
        val containers = ArrayList<DidlObject>()
        val items = ArrayList<DidlObject>()
        var start = 0
        while (true) {
            val p = browse(objectId, "BrowseDirectChildren", start, pageSize)
            containers += p.didl.containers
            items += p.didl.items
            var n = p.returned
            if (n == 0) n = p.didl.containers.size + p.didl.items.size
            start += n
            if (n == 0 || (p.total > 0 && start >= p.total) || (p.total == 0 && n < pageSize)) break
        }
        return Didl(containers, items)
    }

    /** Visits every item below [objectId], depth first. */
    suspend fun walk(objectId: String, visit: (DidlObject) -> Unit) {
        val seen = hashSetOf(objectId)
        suspend fun rec(id: String, depth: Int) {
            if (depth > 12) return
            val kids = children(id)
            kids.items.forEach(visit)
            for (c in kids.containers) {
                if (!seen.add(c.id)) continue
                rec(c.id, depth + 1)
            }
        }
        rec(objectId, 0)
    }
}

// ---------------------------------------------------------------- XPushList

/**
 * Sony's XPushList service: it names the container holding the images
 * selected on the camera and receives transfer start/progress/end, which
 * makes the camera show the transfer as finished.
 */
class PushList private constructor(private val http: Http, private val svc: Service, private val actions: Map<String, List<String>>) {

    /** Invokes [action], passing [values] to its in-arguments in SCPD order. */
    suspend fun call(action: String, vararg values: String): Map<String, String> {
        val names = actions[action] ?: throw IOException("XPushList has no $action action")
        val args = names.mapIndexed { i, n -> n to (values.getOrNull(i) ?: "0") }
        return http.soap(svc.controlUrl, svc.serviceType, action, args)
    }

    /** [call] for progress reports, whose failure must not stop a transfer. */
    suspend fun notify(action: String, vararg values: String, debug: (String) -> Unit = {}) {
        try {
            call(action, *values)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debug("$action: ${e.message}")
        }
    }

    companion object {
        /** Null if the camera has no usable XPushList service. */
        suspend fun load(http: Http, dev: Device, debug: (String) -> Unit = {}): PushList? {
            val svc = dev.service("XPushList") ?: return null.also { debug("no XPushList service") }
            if (svc.scpdUrl.isEmpty()) return null
            return try {
                val actions = parseScpd(http.get(svc.scpdUrl)).associate { it.name to it.inArgs }
                PushList(http, svc, actions)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debug("XPushList: ${e.message}")
                null
            }
        }
    }
}
