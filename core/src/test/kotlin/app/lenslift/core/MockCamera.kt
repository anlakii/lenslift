package app.lenslift.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Collections

const val TEST_DESC = """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:av="urn:schemas-sony-com:av">
 <device>
  <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
  <friendlyName>ILCE-6600</friendlyName>
  <manufacturer>Sony Corporation</manufacturer>
  <modelName>SonyImagingDevice</modelName>
  <serviceList>
   <service>
    <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
    <serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId>
    <SCPDURL>/CdsDesc.xml</SCPDURL>
    <controlURL>/upnp/control/ContentDirectory</controlURL>
    <eventSubURL></eventSubURL>
   </service>
   <service>
    <serviceType>urn:schemas-sony-com:service:XPushList:1</serviceType>
    <serviceId>urn:schemas-sony-com:serviceId:XPushList</serviceId>
    <SCPDURL>/XPushListDesc.xml</SCPDURL>
    <controlURL>/upnp/control/XPushList</controlURL>
    <eventSubURL></eventSubURL>
   </service>
  </serviceList>
 </device>
</root>"""

/** The XPushList SCPD of an ILCE-6600 (firmware 1.10). */
const val TEST_PUSH_SCPD = """<?xml version="1.0" encoding="utf-8"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0"><actionList>
 <action><name>X_GetPushRoot</name><argumentList><argument><name>ObjectID</name><direction>out</direction><relatedStateVariable>X_A_ARG_TYPE_ObjectID</relatedStateVariable></argument></argumentList></action>
 <action><name>X_TransferStart</name></action>
 <action><name>X_TransferEnd</name><argumentList><argument><name>ErrCode</name><direction>in</direction><relatedStateVariable>X_A_ARG_TYPE_ErrCode</relatedStateVariable></argument></argumentList></action>
 <action><name>X_TransferProgress</name><argumentList>
  <argument><name>NumTotal</name><direction>in</direction><relatedStateVariable>>X_A_ARG_TYPE_NumTotal</relatedStateVariable></argument>
  <argument><name>NumTransferd</name><direction>in</direction><relatedStateVariable>>X_A_ARG_TYPE_NumTransferd</relatedStateVariable></argument>
 </argumentList></action>
</actionList></scpd>"""

private val reObjectId = Regex("<ObjectID>([^<]*)</ObjectID>")
private val reStart = Regex("<StartingIndex>(\\d+)</StartingIndex>")
private val reArgValue = Regex("<(?:ErrCode|NumTotal|NumTransferd)>([^<]*)<")

/**
 * A camera in Send to Smartphone mode: a PushRoot container with two photos,
 * one item per page to exercise pagination; the very first SOAP request
 * fails, like a freshly connected camera's can.
 */
class MockCamera(private val resizedOnly: Boolean = false) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url = "http://127.0.0.1:${server.address.port}"
    val pushLog: MutableList<String> = Collections.synchronizedList(ArrayList())
    @Volatile var browses = 0

    val files: Map<String, ByteArray> = mapOf(
        "/ORG_DSC00001.JPG" to jpegWithExif(
            buildTiff(
                listOf(ascii(0x010F, "SONY"), ascii(0x0110, "ILCE-6600")),
                listOf(rational(0x829A, 1, 250), rational(0x829D, 28, 10), short(0x8827, 400), ascii(0xA434, "E 35mm F1.8 OSS")),
            ),
            pad = 5000,
        ),
        "/LRG_DSC00001.JPG" to ByteArray(1500) { 'L'.code.toByte() },
        "/SM_DSC00001.JPG" to "small".toByteArray(),
        "/TN_DSC00001.JPG" to "tn1".toByteArray(),
        "/ORG_DSC00002.JPG" to ByteArray(9000) { 'B'.code.toByte() },
        "/LRG_DSC00002.JPG" to ByteArray(1600) { 'M'.code.toByte() },
        "/SM_DSC00002.JPG" to "small".toByteArray(),
        "/TN_DSC00002.JPG" to "tn2".toByteArray(),
    )

    init {
        server.createContext("/dd.xml") { it.reply(TEST_DESC.toByteArray()) }
        server.createContext("/XPushListDesc.xml") { it.reply(TEST_PUSH_SCPD.toByteArray()) }
        server.createContext("/upnp/control/ContentDirectory") { contentDirectory(it) }
        server.createContext("/upnp/control/XPushList") { ex ->
            val body = ex.requestBody.readBytes().decodeToString()
            val action = ex.requestHeaders.getFirst("SOAPACTION").trim('"').substringAfter('#')
            val vals = reArgValue.findAll(body).map { it.groupValues[1] }.toList()
            pushLog += "$action(${vals.joinToString(",")})"
            val out = if (action == "X_GetPushRoot") "<ObjectID>PushRoot</ObjectID>" else ""
            ex.reply("""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:${action}Response xmlns:u="urn:schemas-sony-com:service:XPushList:1">$out</u:${action}Response></s:Body></s:Envelope>""".toByteArray())
        }
        server.createContext("/") { ex ->
            val data = files[ex.requestURI.path]
            if (data == null) ex.reply(ByteArray(0), 404) else ex.reply(data)
        }
        server.start()
    }

    val orgSize1 get() = files.getValue("/ORG_DSC00001.JPG").size

    private fun contentDirectory(ex: HttpExchange) {
        if (ex.requestMethod != "POST") return ex.reply(ByteArray(0), 405)
        val first = synchronized(this) { ++browses == 1 }
        val body = ex.requestBody.readBytes().decodeToString()
        if (first) return ex.reply(ByteArray(0), 500)
        val id = reObjectId.find(body)!!.groupValues[1]
        val start = reStart.find(body)!!.groupValues[1].toInt()
        var total = 1
        val didl = when (id) {
            "0" -> """<container id="PushRoot" parentID="0" childCount="2" restricted="1"><dc:title>PushRoot</dc:title><upnp:class>object.container</upnp:class></container>"""
            "PushRoot" -> {
                total = 2
                listOf(
                    """<item id="1" parentID="PushRoot" restricted="1"><dc:title>DSC00001.JPG</dc:title><upnp:class>object.item.imageItem.photo</upnp:class><dc:date>2026-12-01T10:20:30</dc:date>""" +
                        resources("DSC00001.JPG", orgSize1) + "</item>",
                    // No extension in the title: the name comes from the URL.
                    """<item id="2" parentID="PushRoot" restricted="1"><dc:title>DSC00002</dc:title><upnp:class>object.item.imageItem.photo</upnp:class>""" +
                        resources("DSC00002.JPG", 9000) + "</item>",
                )[start]
            }
            else -> ""
        }
        val full = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">$didl</DIDL-Lite>"""
        val esc = full.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        ex.reply("""<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1"><Result>$esc</Result><NumberReturned>1</NumberReturned><TotalMatches>$total</TotalMatches><UpdateID>1</UpdateID></u:BrowseResponse></s:Body></s:Envelope>""".toByteArray())
    }

    private fun resources(name: String, size: Int): String {
        val q = "?%21id%21"
        var res = """<res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG;DLNA.ORG_CI=1">$url/LRG_$name$q</res>""" +
            """<res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_SM;DLNA.ORG_CI=1">$url/SM_$name$q</res>""" +
            """<res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN;DLNA.ORG_CI=1">$url/TN_$name$q</res>"""
        if (!resizedOnly) res += """<res protocolInfo="http-get:*:image/jpeg:*" size="$size" resolution="6000x4000">$url/ORG_$name$q</res>"""
        return res
    }

    override fun close() = server.stop(0)
}

private fun HttpExchange.reply(data: ByteArray, code: Int = 200) {
    sendResponseHeaders(code, if (data.isEmpty()) -1 else data.size.toLong())
    if (data.isNotEmpty()) responseBody.use { it.write(data) }
    close()
}

// ---------------------------------------------------------------- EXIF fixtures

class TEntry(val tag: Int, val typ: Int, val count: Int, val data: ByteArray)

private fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

/** A little-endian TIFF with IFD0 (plus a pointer to the EXIF IFD) and the EXIF IFD. */
fun buildTiff(ifd0: List<TEntry>, exif: List<TEntry>): ByteArray {
    val ifd0Off = 8
    val exifOff = ifd0Off + 2 + (ifd0.size + 1) * 12 + 4
    val dataOff = exifOff + 2 + exif.size * 12 + 4
    val buf = ByteArray(dataOff)
    val data = java.io.ByteArrayOutputStream()
    fun put(at: Int, b: ByteArray) = b.copyInto(buf, at)
    put(0, "II".toByteArray()); put(2, le16(42)); put(4, le32(ifd0Off))
    fun table(at: Int, entries: List<TEntry>) {
        put(at, le16(entries.size))
        entries.forEachIndexed { i, e ->
            val p = at + 2 + i * 12
            put(p, le16(e.tag)); put(p + 2, le16(e.typ)); put(p + 4, le32(e.count))
            if (e.data.size <= 4) put(p + 8, e.data) else {
                put(p + 8, le32(dataOff + data.size()))
                data.write(e.data)
            }
        }
    }
    table(ifd0Off, ifd0 + TEntry(0x8769, 4, 1, le32(exifOff)))
    table(exifOff, exif)
    return buf + data.toByteArray()
}

fun ascii(tag: Int, s: String) = TEntry(tag, 2, s.length + 1, s.toByteArray() + 0)
fun rational(tag: Int, num: Int, den: Int) = TEntry(tag, 5, 1, le32(num) + le32(den))
fun short(tag: Int, v: Int) = TEntry(tag, 3, 1, le16(v))

fun jpegWithExif(tiff: ByteArray, pad: Int = 0): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 4, 0, 0))
    val seg = "Exif\u0000\u0000".toByteArray() + tiff
    out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((seg.size + 2) shr 8).toByte(), (seg.size + 2).toByte()))
    out.write(seg)
    out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2))
    out.write(ByteArray(pad) { 0x55 })
    out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
    return out.toByteArray()
}
