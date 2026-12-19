package app.lenslift

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Android 17: the camera is unreachable until ACCESS_LOCAL_NETWORK is granted, and the app says so. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class LocalNetworkTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun asksForLocalNetworkAccess() {
        val app = ApplicationProvider.getApplicationContext<LensliftApplication>()
        // Launch asks for it (together with notifications) in one request.
        val asked = shadowOf(compose.activity).lastRequestedPermission
        assertTrue("requested: ${asked?.requestedPermissions?.toList()}",
            asked?.requestedPermissions?.contains("android.permission.ACCESS_LOCAL_NETWORK") == true)
        compose.onNodeWithText("Allow local network access").assertExists()

        // Granted in Settings while the app is in the background: the banner goes away on resume.
        shadowOf(app).grantPermissions("android.permission.ACCESS_LOCAL_NETWORK")
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Allow local network access").fetchSemanticsNodes().isEmpty())
    }
}
