package app.lenslift.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.time.ZoneId

class ResourceTest {
    @Test fun originalRes() {
        val res = listOf(
            Res(protocolInfo = "http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG", size = "99999999", url = "http://c/LRG_A.JPG"),
            Res(protocolInfo = "http-get:*:image/jpeg:*", size = "13533184", url = "http://c/ORG_A.JPG?%21x%21"),
        )
        assertEquals(res[1].url, originalRes(res)?.url)
        // A profile on every resource: fall back to the ORG_ URL prefix.
        val all = listOf(res[0], res[1].copy(protocolInfo = "http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG"))
        assertEquals(res[1].url, originalRes(all)?.url)
        assertNull("a resized-only item must have no original", originalRes(res.take(1)))
    }

    @Test fun bestRes() {
        val res = mutableListOf(
            Res(protocolInfo = "http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN", url = "tn"),
            Res(protocolInfo = "http-get:*:image/jpeg:*", url = "orig"),
            Res(protocolInfo = "http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG", url = "lrg"),
        )
        assertEquals("orig", bestRes(res)?.url)
        res[0] = res[0].copy(size = "999999")
        assertEquals("tn", bestRes(res)?.url)
    }

    @Test fun naming() {
        val r = Res(protocolInfo = "http-get:*:image/jpeg:*", url = "http://c/ORG_DSC00002.JPG?%21id%21")
        assertEquals("DSC00002.JPG", fileNameFor(DidlObject(id = "2", title = "DSC00002"), r))
        assertEquals("a_b.JPG", fileNameFor(DidlObject(title = "x\\a:b.JPG"), r))
        assertEquals("item_7.MP4", fileNameFor(DidlObject(id = "7"), Res(protocolInfo = "http-get:*:video/mp4:*")))
        val d = parseDidlDate("2026-12-01T10:20:30", ZoneId.of("Europe/Zagreb"))!!
        assertEquals("2026-12-01", d.day)
        assertEquals("2026-12-01", parseDidlDate("2026-12-01T23:30:00-08:00")!!.day)
        assertNull(parseDidlDate("garbage"))
        assertEquals(12, photoKey("DSC00001.JPG", "2026-12-01T10:20:30").length)
    }

    @Test fun editTags() {
        assertEquals(listOf("a", "c"), editTags(listOf("b", "a"), listOf(" c ", "", "a", "x".repeat(65)), listOf("b")))
        assertEquals(emptyList<String>(), editTags(listOf("a"), emptyList(), listOf("a")))
    }

    @Test fun soapAndDevice() {
        val dev = parseDevice("http://192.168.122.1:64321/dd.xml", TEST_DESC.toByteArray())
        assertEquals("SonyImagingDevice", dev.modelName)
        assertEquals("http://192.168.122.1:64321/upnp/control/ContentDirectory", dev.service("ContentDirectory")?.controlUrl)
        val actions = parseScpd(TEST_PUSH_SCPD.toByteArray()).associate { it.name to it.inArgs }
        assertEquals(listOf("NumTotal", "NumTransferd"), actions["X_TransferProgress"])
        val fault = parseSoap(
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault><faultcode>s:Client</faultcode><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>701</errorCode></UPnPError></detail></s:Fault></s:Body></s:Envelope>""".toByteArray(),
        )
        assertTrue(fault.fault!!.contains("errorCode=701"))
        val env = buildSoapEnvelope("urn:x", "Browse", listOf("ObjectID" to "a<b"))
        assertTrue(env.contains("<ObjectID>a&lt;b</ObjectID>"))
    }

    @Test fun ssdpParse() {
        val r = parseSsdpResponse("192.168.122.1", "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.122.1:64321/dd.xml\r\nST: x\r\nUSN: y\r\n\r\n")!!
        assertEquals("http://192.168.122.1:64321/dd.xml", r.location)
        assertEquals(
            listOf("http://h/dd.xml", "http://192.168.122.1:64321/dd.xml", "http://192.168.122.1:64321/DmsDescPush.xml", "http://192.168.122.1:64321/DmsDesc.xml"),
            candidateLocations("http://h/dd.xml", emptyList()),
        )
    }
}

class ExifTest {
    private val tiff = buildTiff(
        listOf(ascii(0x010F, "SONY"), ascii(0x0110, "ILCE-6600")),
        listOf(
            rational(0x829A, 1, 250), rational(0x829D, 28, 10), short(0x8827, 400),
            rational(0x920A, 35, 1), short(0xA405, 52), ascii(0xA434, "E 35mm F1.8 OSS"),
        ),
    )

    @Test fun reads() {
        val ex = readJpegExif(ByteArrayInputStream(jpegWithExif(tiff)))
        assertEquals(
            Exif(make = "SONY", model = "ILCE-6600", lens = "E 35mm F1.8 OSS", exposure = "1/250", fnumber = 2.8, iso = 400, focal = 35.0, focal35 = 52),
            ex,
        )
        assertEquals("1.3s", formatExposure(13, 10))
    }

    @Test fun rejectsGarbageWithoutCrashing() {
        try {
            readJpegExif(ByteArrayInputStream("not a jpeg".toByteArray()))
            fail("non-JPEG accepted")
        } catch (_: java.io.IOException) {
        }
        // Truncated and corrupted data must fail cleanly with an IOException.
        val full = jpegWithExif(tiff)
        for (n in full.indices step 7) {
            try { readJpegExif(ByteArrayInputStream(full.copyOf(n))) } catch (_: java.io.IOException) {}
        }
        for (i in 20 until full.size step 3) {
            val bad = full.copyOf()
            bad[i] = (bad[i].toInt() xor 0xFF).toByte()
            try { readJpegExif(ByteArrayInputStream(bad)) } catch (_: java.io.IOException) {}
        }
    }
}

class QueryTest {
    private val photos = listOf(
        Photo(key = "a", name = "DSC2.JPG", day = "2026-12-01", taken = 2, kind = "photo", onCamera = true, exif = Exif(iso = 800, fnumber = 2.8, focal = 35.0, lens = "E 35mm")),
        Photo(key = "b", name = "DSC10.JPG", day = "2026-12-02", taken = 3, kind = "photo", local = "/x", favorite = true, tags = listOf("trip")),
        Photo(key = "c", name = "C0001.MP4", day = "2026-12-02", taken = 1, kind = "video", onCamera = true, hidden = true),
    )

    @Test fun filtersAndCounts() {
        val v = buildLibraryView(photos, Filter(), Sort.NEWEST)
        assertEquals(listOf("b", "a"), v.shown.map { it.key })
        assertEquals(1, v.viewCounts[View.HIDDEN])
        assertEquals(1, v.viewCounts[View.REMOTE])
        assertEquals(listOf("2026-12-02", "2026-12-01"), v.days.map { it.value })
        assertEquals(listOf("a"), buildLibraryView(photos, Filter(query = "iso800 f2.8 35mm"), Sort.NEWEST).shown.map { it.key })
        assertEquals(listOf("b"), buildLibraryView(photos, Filter(tag = "trip"), Sort.NEWEST).shown.map { it.key })
        assertEquals(listOf("c"), buildLibraryView(photos, Filter(view = View.HIDDEN, kind = Kind.VIDEO), Sort.NEWEST).shown.map { it.key })
        assertEquals(listOf("a", "b"), buildLibraryView(photos, Filter(), Sort.NAME).shown.map { it.key })
        assertEquals(listOf("a"), buildLibraryView(photos, Filter(to = "2026-12-01"), Sort.NEWEST).shown.map { it.key })
    }
}

/** The whole engine against a mock camera, as the app runs it. */
class EngineTest {
    private fun <T> withEngine(cam: MockCamera, allowResized: Boolean = false, block: suspend (Engine, File) -> T): T {
        val dir = Files.createTempDirectory("lenslift").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val engine = Engine(
            File(dir, "meta"), FolderStore(File(dir, "lib")), { DefaultTransport }, scope,
            Settings(host = cam.url + "/dd.xml", allowResized = allowResized),
        )
        engine.log.verbose = true
        try {
            engine.open()
            engine.setActive(true)
            return runBlocking { withTimeout(30_000) { block(engine, dir) } }
        } catch (e: Throwable) {
            engine.log.lines.value.forEach { println(it.text) }
            throw e
        } finally {
            scope.cancel()
            cam.close()
            dir.deleteRecursively()
        }
    }

    private suspend fun until(what: String, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!cond()) {
            if (System.currentTimeMillis() > deadline) fail("timed out waiting for $what")
            delay(50)
        }
    }

    /** Android 17 drops traffic to local addresses without ACCESS_LOCAL_NETWORK; the reason must surface. */
    @Test fun blockedNetworkIsReported() {
        val blocked = object : Transport by DefaultTransport {
            override fun tcpSocket() = object : java.net.Socket() {
                override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) =
                    throw java.net.ConnectException("connect failed: EPERM (Operation not permitted)")
            }
        }
        val dir = Files.createTempDirectory("lenslift").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val engine = Engine(File(dir, "meta"), FolderStore(File(dir, "lib")), { blocked }, scope, Settings())
        try {
            engine.open()
            engine.setActive(true)
            runBlocking {
                withTimeout(10_000) {
                    until("reason") { engine.camera.state.value.unreachable.isNotEmpty() }
                }
            }
            val st = engine.camera.state.value
            assertEquals(CamPhase.WAITING, st.phase)
            assertTrue(st.unreachable, st.unreachable.contains("192.168.122.1:64321") && st.unreachable.contains("EPERM"))
            // Logged once, not every 3 s.
            assertEquals(1, engine.log.lines.value.count { it.text.startsWith("camera not reachable") })
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test fun scansSavesAndFinishes() = withEngine(MockCamera()) { e, dir ->
        until("scan") { e.catalog.photos.value.size == 2 && e.camera.state.value.phase == CamPhase.CONNECTED }
        val p1 = e.catalog.list().first { it.title == "DSC00001.JPG" }
        val p2 = e.catalog.list().first { it.title == "DSC00002" }
        assertEquals("DSC00002.JPG", p2.name)
        assertEquals("2026-12-01", p1.day)
        assertEquals(6000, p1.width)
        until("thumbnails") { e.catalog.list().all { it.thumb } }
        assertEquals("tn1", e.catalog.thumbFile(p1.key).readText())

        // Shooting details straight from the camera, before saving.
        assertEquals(400, e.camera.readDetails(p1.key).iso)
        assertNotNull(e.camera.preview(p1.key))
        assertTrue(e.catalog.get(p1.key)!!.preview)

        assertEquals(2, e.jobs.enqueue(listOf(p1.key, p2.key)))
        assertEquals("already queued", 0, e.jobs.enqueue(listOf(p1.key)))
        until("downloads") { e.jobs.jobs.value.all { it.state == JobState.DONE } }
        val s1 = e.catalog.get(p1.key)!!
        val s2 = e.catalog.get(p2.key)!!
        assertEquals(File(dir, "lib/2026-12-01/DSC00001.JPG").path, s1.local)
        assertEquals(9000L, File(s2.local).length())
        assertEquals(File(dir, "lib/undated/DSC00002.JPG").path, s2.local)
        assertEquals("saved photos are not queued again", 0, e.jobs.enqueue(listOf(p1.key, p2.key)))

        // The catalog survives a restart; nothing is on the camera until it reconnects.
        e.catalog.save()
        val again = Catalog(File(dir, "meta"), e.store, CoroutineScope(Dispatchers.IO))
        again.open()
        again.awaitReady()
        val r1 = again.get(p1.key)!!
        assertFalse(r1.onCamera)
        assertTrue(r1.isSaved && r1.thumb && r1.exif?.iso == 400)
    }

    @Test fun pushLogRecordsFinish() {
        val cam = MockCamera()
        withEngine(cam) { e, _ ->
            until("connect") { e.camera.state.value.phase == CamPhase.CONNECTED }
            e.camera.finishTransfer()
            assertEquals(listOf("X_TransferEnd(0)"), cam.pushLog.toList())
        }
    }

    /** With Sending Target Size = 2M the camera offers no original: nothing may be saved unless allowed. */
    @Test fun resizedOnlyRefused() = withEngine(MockCamera(resizedOnly = true)) { e, _ ->
        until("scan") { e.catalog.photos.value.size == 2 && e.camera.state.value.phase == CamPhase.CONNECTED }
        e.jobs.enqueue(e.catalog.photos.value.keys)
        until("failures") { e.jobs.jobs.value.all { it.state == JobState.FAILED } }
        assertTrue(e.jobs.jobs.value.first().error.contains("Sending Target Size"))
        assertTrue(e.catalog.list().none { it.isSaved })

        e.settings = e.settings.copy(allowResized = true)
        assertEquals(2, e.jobs.retryFailed())
        until("resized downloads") { e.jobs.jobs.value.all { it.state == JobState.DONE } }
        assertEquals(setOf(1500L, 1600L), e.catalog.list().map { File(it.local).length() }.toSet())
        assertTrue(e.jobs.jobs.value.all { it.resized })
    }

    @Test fun zipExport() = withEngine(MockCamera()) { e, _ ->
        until("scan") { e.catalog.photos.value.size == 2 && e.camera.state.value.phase == CamPhase.CONNECTED }
        val out = java.io.ByteArrayOutputStream()
        val n = exportZip(e.catalog.list(), out, e.store, e.camera, e.http)
        assertEquals(2, n)
        val names = java.util.zip.ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            generateSequence { z.nextEntry }.map { it.name }.toList()
        }
        assertEquals(setOf("2026-12-01/DSC00001.JPG", "DSC00002.JPG"), names.toSet())
    }
}

class WifiQrTest {
    @Test fun sonyFormat() {
        assertEquals(
            WifiCredentials("DIRECT-hQB2:ILCE-6600", "3SrGHXv1", "ILCE-6600"),
            parseWifiQr("W01:S:hQB2;P:3SrGHXv1;C:ILCE-6600;M:ACxxxxxxxxxx;"),
        )
        assertEquals("DIRECT-AbCd:ILCE-6600", parseWifiQr("W01:S:DIRECT-AbCd:ILCE-6600;P:x;")?.ssid)
    }

    @Test fun standardFormat() {
        assertEquals(WifiCredentials("My;Net", "p:w"), parseWifiQr("WIFI:T:WPA;S:My\\;Net;P:p\\:w;;"))
        assertNull(parseWifiQr("https://example.com"))
        assertNull(parseWifiQr("W01:P:nossid;"))
    }
}
