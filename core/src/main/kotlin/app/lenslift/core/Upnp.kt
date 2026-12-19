package app.lenslift.core

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/** A UPnP root device with the services of all its embedded devices. */
data class Device(
    val descUrl: String,
    val deviceType: String,
    val friendlyName: String,
    val manufacturer: String,
    val modelName: String,
    val services: List<Service>,
) {
    /** The first service whose type contains [name], e.g. "ContentDirectory". */
    fun service(name: String): Service? = services.firstOrNull { name in it.serviceType }
}

/** Service URLs are resolved to absolute URLs. */
data class Service(
    val serviceType: String,
    val serviceId: String,
    val scpdUrl: String,
    val controlUrl: String,
    val eventUrl: String,
)

/** An SCPD action and the names of its in-arguments, in order. */
data class ScpdAction(val name: String, val inArgs: List<String>)

private val dbf: DocumentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
    isNamespaceAware = true
    isExpandEntityReferences = false
    // Not every parser knows every feature (Android's doesn't); best effort.
    for ((f, v) in listOf(
        "http://apache.org/xml/features/disallow-doctype-decl" to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
    )) runCatching { setFeature(f, v) }
}

private fun parseXml(bytes: ByteArray): Element =
    synchronized(dbf) { dbf.newDocumentBuilder() }.parse(ByteArrayInputStream(bytes)).documentElement

private fun parseXml(text: String): Element =
    synchronized(dbf) { dbf.newDocumentBuilder() }.parse(InputSource(StringReader(text))).documentElement

private val Node.local: String get() = localName ?: nodeName.substringAfter(':')

private fun Element.kids(name: String? = null): List<Element> {
    val out = ArrayList<Element>()
    val nodes = childNodes
    for (i in 0 until nodes.length) {
        val n = nodes.item(i)
        if (n is Element && (name == null || n.local == name)) out += n
    }
    return out
}

private fun Element.kid(name: String): Element? = kids(name).firstOrNull()
private fun Element.text(name: String): String = kid(name)?.textContent?.trim() ?: ""

fun parseDevice(descUrl: String, body: ByteArray): Device {
    val root = parseXml(body)
    var base = URI(descUrl)
    root.text("URLBase").takeIf { it.isNotEmpty() }?.let { b -> runCatching { URI(b) }.onSuccess { base = it } }
    fun resolve(ref: String): String {
        val r = ref.trim()
        if (r.isEmpty()) return ""
        return runCatching { base.resolve(r).toString() }.getOrDefault(r)
    }
    val dev = root.kid("device") ?: throw IllegalArgumentException("$descUrl has no device element")
    val services = ArrayList<Service>()
    fun walk(d: Element) {
        for (s in d.kid("serviceList")?.kids("service").orEmpty()) {
            services += Service(
                serviceType = s.text("serviceType"),
                serviceId = s.text("serviceId"),
                scpdUrl = resolve(s.text("SCPDURL")),
                controlUrl = resolve(s.text("controlURL")),
                eventUrl = resolve(s.text("eventSubURL")),
            )
        }
        for (sub in d.kid("deviceList")?.kids("device").orEmpty()) walk(sub)
    }
    walk(dev)
    return Device(
        descUrl = descUrl,
        deviceType = dev.text("deviceType"),
        friendlyName = dev.text("friendlyName"),
        manufacturer = dev.text("manufacturer"),
        modelName = dev.text("modelName"),
        services = services,
    )
}

fun parseScpd(body: ByteArray): List<ScpdAction> {
    val root = parseXml(body)
    return root.kid("actionList")?.kids("action").orEmpty().map { a ->
        ScpdAction(
            name = a.text("name"),
            inArgs = a.kid("argumentList")?.kids("argument").orEmpty()
                .filter { it.text("direction").equals("in", ignoreCase = true) }
                .map { it.text("name") },
        )
    }
}

private fun xmlEscape(s: String) = buildString {
    for (c in s) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\'' -> append("&#39;")
        else -> append(c)
    }
}

fun buildSoapEnvelope(serviceType: String, action: String, args: List<Pair<String, String>>): String = buildString {
    append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
    append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
    append("<u:$action xmlns:u=\"$serviceType\">")
    for ((n, v) in args) append("<$n>").append(xmlEscape(v)).append("</$n>")
    append("</u:$action></s:Body></s:Envelope>")
}

data class SoapResult(val fields: Map<String, String>, val fault: String?)

/** The text of each child of the Body's response element, or a Fault's leaf values. */
fun parseSoap(body: ByteArray): SoapResult {
    val env = parseXml(body)
    val resp = env.kid("Body")?.kids()?.firstOrNull() ?: return SoapResult(emptyMap(), null)
    if (resp.local == "Fault") {
        val leaves = ArrayList<String>()
        fun walk(e: Element) {
            val k = e.kids()
            if (k.isEmpty()) {
                val t = e.textContent.trim()
                if (t.isNotEmpty()) leaves += "${e.local}=$t"
            } else k.forEach(::walk)
        }
        walk(resp)
        return SoapResult(emptyMap(), leaves.joinToString(" ").ifEmpty { "fault" })
    }
    return SoapResult(resp.kids().associate { it.local to it.textContent }, null)
}

data class Didl(val containers: List<DidlObject>, val items: List<DidlObject>)

fun parseDidl(xml: String): Didl {
    if (xml.isBlank()) return Didl(emptyList(), emptyList())
    val root = parseXml(xml)
    fun obj(e: Element) = DidlObject(
        id = e.getAttribute("id"),
        parentId = e.getAttribute("parentID"),
        childCount = e.getAttribute("childCount"),
        title = e.kid("title")?.textContent ?: "",
        upnpClass = e.kid("class")?.textContent ?: "",
        date = e.kid("date")?.textContent ?: "",
        res = e.kids("res").map {
            Res(
                protocolInfo = it.getAttribute("protocolInfo"),
                size = it.getAttribute("size"),
                resolution = it.getAttribute("resolution"),
                url = it.textContent ?: "",
            )
        },
    )
    return Didl(root.kids("container").map(::obj), root.kids("item").map(::obj))
}
