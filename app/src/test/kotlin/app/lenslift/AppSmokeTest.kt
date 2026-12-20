package app.lenslift

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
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

    @Before fun seed() = SampleLibrary.seed(ApplicationProvider.getApplicationContext())

    @Test fun screens() {
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Select day").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Save 22 new").assertDoesNotExist() // camera offline: no save button
        compose.onNodeWithText("Everything you saved is here", substring = true).assertExists() // the connect card
        compose.onNodeWithText("Quick connect", substring = true).assertDoesNotExist() // nothing saved yet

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
