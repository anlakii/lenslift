package app.lenslift.shots

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import app.lenslift.MainActivity
import app.lenslift.LensliftApplication
import app.lenslift.SampleLibrary
import app.lenslift.SavedCamera
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import coil3.request.crossfade
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.File

/**
 * Renders the main screens to app/build/screenshots for review (and as a CI artifact).
 * SDK 34: Robolectric's native renderer crashes on 36/37.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi", sdk = [34], application = ScreenshotApp::class)
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val lenslift get() = ApplicationProvider.getApplicationContext<LensliftApplication>()

    /** Lets Coil finish decoding and animations settle. */
    private fun settle() = repeat(12) {
        Thread.sleep(40)
        compose.waitForIdle()
    }

    /** Saves the whole screen, sheets and dialogs included. */
    private fun shot(name: String) {
        settle()
        File("build/screenshots").mkdirs()
        captureScreenRoboImage("build/screenshots/$name.png")
    }

    // One test: Robolectric hands later tests in the same JVM stale frames.
    @Test fun screens() {
        lenslift.cameras.remember(SavedCamera("DIRECT-QbC4:ILCE-6600", "pass1234", "ILCE-6600", 1))
        settle()
        shot("0-welcome")

        SampleLibrary.seed(lenslift)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Select day").fetchSemanticsNodes().isNotEmpty() }
        shot("1-library")
        compose.onAllNodesWithText("Select day").onFirst().performClick()
        shot("2-selection")
        compose.onNodeWithContentDescription("Clear selection").performClick()
        compose.onNodeWithContentDescription("Filters and sorting").performClick()
        shot("3-filters")
        Espresso.pressBack()
        settle()
        compose.onAllNodes(hasContentDescription("DSC03218.JPG")).onFirst().performClick()
        shot("4-viewer")
        compose.onNodeWithContentDescription("Details").performClick()
        shot("5-viewer-info")
        Espresso.pressBack()
        settle()
        Espresso.pressBack()
        settle()
        compose.onNodeWithContentDescription("Transfers").performClick()
        shot("6-transfers")
    }
}

/**
 * Robolectric's native renderer aborts when Coil decodes on its background threads
 * (its JNI setup can't find java.nio classes there), so screenshots decode on the main thread.
 */
class ScreenshotApp : app.lenslift.LensliftApplication() {
    // Each test gets an empty library of its own: Robolectric keeps files between tests,
    // and the previous test's app may still be writing its catalog.
    override fun libraryDir(): java.io.File = java.nio.file.Files.createTempDirectory("lenslift-shot").toFile()

    override fun imageLoaderBuilder(context: coil3.PlatformContext) = super.imageLoaderBuilder(context)
        .coroutineContext(kotlinx.coroutines.Dispatchers.Main.immediate)
        .fetcherCoroutineContext(kotlinx.coroutines.Dispatchers.Main.immediate)
        .decoderCoroutineContext(kotlinx.coroutines.Dispatchers.Main.immediate)
        .crossfade(false)
}
