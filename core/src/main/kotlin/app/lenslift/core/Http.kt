package app.lenslift.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL

/**
 * How sockets reach the camera. On Android the camera's Wi-Fi has no
 * internet, so the system would route traffic over mobile data: the app's
 * transport binds every socket to the Wi-Fi network instead.
 */
interface Transport {
    fun open(url: URL): HttpURLConnection
    fun udpSocket(): DatagramSocket
    fun tcpSocket(): Socket

    /** Called around an SSDP search, e.g. to hold Android's multicast lock. */
    fun <T> multicast(block: () -> T): T = block()
}

object DefaultTransport : Transport {
    override fun open(url: URL) = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
    override fun udpSocket() = DatagramSocket()
    override fun tcpSocket() = Socket(Proxy.NO_PROXY)
}

class HttpException(message: String, val code: Int = 0) : IOException(message)

const val USER_AGENT = "Lenslift/1.0 UPnP/1.0"

/** HTTP and SOAP over a [Transport] that may change as networks come and go. */
class Http(private val transport: () -> Transport) {

    fun connection(url: String, method: String = "GET"): HttpURLConnection {
        val c = transport().open(URL(url))
        c.requestMethod = method
        c.connectTimeout = 5_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", USER_AGENT)
        return c
    }

    /** Fetches a small document (descriptions, SCPDs, thumbnails). */
    suspend fun get(url: String, limit: Int = 16 shl 20, timeoutMs: Int = 30_000): ByteArray {
        val c = connection(url)
        c.readTimeout = timeoutMs
        return withConnection(c) {
            val code = c.responseCode
            if (code != 200) throw HttpException("GET $url: HTTP $code ${c.responseMessage ?: ""}".trim(), code)
            c.inputStream.use { it.readLimited(limit) }
        }
    }

    /** Streams a GET response to [block]; the connection is closed afterwards. */
    suspend fun <T> stream(url: String, block: (conn: HttpURLConnection, body: InputStream) -> T): T {
        val c = connection(url)
        return withConnection(c) {
            val code = c.responseCode
            if (code != 200) throw HttpException("HTTP $code ${c.responseMessage ?: ""}".trim(), code)
            c.inputStream.use { block(c, it) }
        }
    }

    /** Invokes a SOAP action and returns the response's out arguments. */
    suspend fun soap(controlUrl: String, serviceType: String, action: String, args: List<Pair<String, String>>): Map<String, String> {
        val body = buildSoapEnvelope(serviceType, action, args).toByteArray()
        val c = connection(controlUrl, "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
        c.setRequestProperty("SOAPACTION", "\"$serviceType#$action\"")
        c.setFixedLengthStreamingMode(body.size)
        return withConnection(c) {
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val resp = stream?.use { it.readLimited(64 shl 20) } ?: ByteArray(0)
            val parsed = runCatching { parseSoap(resp) }
            val r = parsed.getOrNull()
            when {
                r?.fault != null -> throw HttpException("$action: SOAP fault (HTTP $code): ${r.fault}", code)
                code != 200 -> throw HttpException("$action: HTTP $code", code)
                r == null -> throw IOException("$action: parsing response: ${parsed.exceptionOrNull()?.message}")
            }
            r!!.fields
        }
    }

    /** Whether a TCP connection to host:port succeeds; returns the local address used. */
    suspend fun probe(host: String, port: Int, timeoutMs: Int = 1500, onFail: (String) -> Unit = {}): InetAddress? =
        withContext(Dispatchers.IO) {
            try {
                transport().tcpSocket().use { s ->
                    s.connect(InetSocketAddress(host, port), timeoutMs)
                    s.localAddress
                }
            } catch (e: IOException) {
                onFail("$host:$port: ${e.message ?: e.javaClass.simpleName}")
                null
            } catch (e: IllegalArgumentException) {
                onFail("$host:$port: ${e.message}")
                null
            } catch (e: SecurityException) { // e.g. a permission the platform enforces on sockets
                onFail("$host:$port: ${e.message}")
                null
            }
        }

    fun currentTransport(): Transport = transport()
}

/**
 * Runs blocking work on a connection so that cancelling the coroutine aborts
 * it: HttpURLConnection reads don't respond to interrupts, but disconnecting
 * from another thread makes them fail at once.
 */
suspend fun <T> withConnection(c: HttpURLConnection, block: () -> T): T = coroutineScope {
    val watcher = launch(Dispatchers.IO) {
        try {
            awaitCancellation()
        } finally {
            c.disconnect()
        }
    }
    try {
        withContext(Dispatchers.IO) { block() }
    } finally {
        watcher.cancel()
    }
}

fun InputStream.readLimited(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (total < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - total))
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}
