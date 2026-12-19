package app.lenslift

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.lenslift.ui.AppViewModel
import app.lenslift.ui.ConnectDialog
import app.lenslift.ui.LensliftTheme
import app.lenslift.ui.SettingsDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The dialogs with text fields, rendered on their own with the real view model. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DialogsTest {
    @get:Rule val compose = createComposeRule()
    private val vm by lazy { AppViewModel(ApplicationProvider.getApplicationContext<LensliftApplication>()) }

    @Test fun settings() {
        compose.setContent { LensliftTheme { SettingsDialog(vm) {} } }
        compose.onNodeWithText("Save resized versions").assertExists()
        compose.onNodeWithText("Camera address (optional)").assertExists()
    }

    @Test fun connect() {
        compose.setContent { LensliftTheme { ConnectDialog(vm, onJoin = {}, onScan = {}) {} } }
        compose.onNodeWithText("Scan QR code").assertExists()
        compose.onNodeWithText("SSID").assertExists()
        compose.onNodeWithText("Open Wi-Fi settings instead").assertExists()
    }
}
