package app.lenslift

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import app.lenslift.core.DidlObject
import app.lenslift.core.Exif
import app.lenslift.core.Res
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Starts the real app on the JVM (Application, engine, network callbacks,
 * MediaStore) with a seeded catalog and walks through every screen.
 */
// The Settings and Wi-Fi dialogs are covered by DialogsTest: with the whole app
// behind them, Robolectric never reports Compose idle once one of them opens.
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [36])
@OptIn(ExperimentalTestApi::class)
class AppSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val lenses = listOf("E 18-135mm F3.5-5.6 OSS", "E 35mm F1.8 OSS", "FE 70-350mm F4.5-6.3 G OSS")

    @Before fun seed() {
        val app = ApplicationProvider.getApplicationContext<LensliftApplication>()
        val catalog = app.engine.catalog
        val objs = (0 until 22).map { i ->
            val day = "2026-12-${11 + i / 8}"
            val video = i % 9 == 5
            val name = if (video) "C%04d.MP4".format(100 + i) else "DSC%05d.JPG".format(3200 + i)
            val base = "http://192.168.122.1:60151/"
            DidlObject(
                id = "item-$i", title = name, date = "${day}T%02d:%02d:00".format(9 + i % 8, (i * 7) % 60),
                upnpClass = if (video) "object.item.videoItem" else "object.item.imageItem.photo",
                res = listOf(
                    Res("http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN", url = "${base}TN_$i"),
                    Res("http-get:*:${if (video) "video/mp4" else "image/jpeg"}:*", size = "${8_000_000 + i * 137_000}", resolution = "6000x4000", url = "${base}ORG_$i"),
                ),
            )
        }
        catalog.merge(objs, complete = true)
        for ((i, p) in catalog.list().withIndex()) {
            catalog.thumbFile(p.key).outputStream().use { thumb(i).compress(Bitmap.CompressFormat.JPEG, 85, it) }
            catalog.update(p.key) {
                it.copy(
                    thumb = true,
                    favorite = i % 6 == 1,
                    local = if (i % 4 == 0) "content://media/external/images/media/${1000 + i}" else "",
                    localName = if (i % 4 == 0) "Pictures/Lenslift/${it.day}/${it.name}" else "",
                    tags = if (i % 5 == 2) listOf("holiday") else emptyList(),
                    exif = if (it.kind == "photo") Exif(make = "SONY", model = "ILCE-6600", lens = lenses[i % 3], exposure = "1/250", fnumber = 2.8, iso = 400, focal = 35.0, focal35 = 52) else null,
                )
            }
        }
    }

    /** A sky-and-hills "photo" like sony-cli's demo camera draws. */
    private fun thumb(seed: Int): Bitmap {
        val b = Bitmap.createBitmap(160, 107, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val hue = (seed * 47 % 360).toFloat()
        val sky = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.95f))
        val low = android.graphics.Color.HSVToColor(floatArrayOf((hue + 30) % 360, 0.3f, 0.7f))
        c.drawRect(0f, 0f, 160f, 107f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 107f, sky, low, Shader.TileMode.CLAMP) })
        c.drawCircle(30f + seed * 13 % 100, 30f, 12f, Paint().apply { color = android.graphics.Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.3f, 1f)) })
        val hill = Paint().apply { color = android.graphics.Color.HSVToColor(floatArrayOf((hue + 120) % 360, 0.5f, 0.4f)) }
        c.drawOval(-40f, 70f, 120f, 150f, hill)
        c.drawOval(60f, 78f, 220f, 160f, Paint().apply { color = android.graphics.Color.HSVToColor(floatArrayOf((hue + 100) % 360, 0.55f, 0.3f)) })
        return b
    }

    @Test fun screens() {
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Select day").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Save 22 new").assertDoesNotExist() // camera offline: no save button
        compose.onNodeWithText("Camera not connected", substring = true).assertExists()

        compose.onAllNodesWithText("Select day").onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("selected", substring = true).assertExists()
        compose.onNodeWithContentDescription("Clear selection").performClick()

        compose.onNodeWithContentDescription("Filters and sorting").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("E 35mm F1.8 OSS", substring = true).assertExists()
        Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithText("Thumbnail size").assertDoesNotExist()

        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("DSC03218.JPG")).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Details").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Shooting details").assertExists()
        compose.onNodeWithText("ƒ/2.8").assertExists()
        Espresso.pressBack()
        compose.waitForIdle()
        Espresso.pressBack()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Transfers").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("No transfers yet").assertExists()
        Espresso.pressBack()
        compose.waitForIdle()

        compose.onNodeWithText("Lenslift", substring = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Camera not connected").assertExists()
        compose.onNodeWithText("Connect…").assertExists()
    }
}
