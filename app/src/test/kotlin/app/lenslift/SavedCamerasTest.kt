package app.lenslift

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SavedCamerasTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<LensliftApplication>()

    @Test fun remembersNewestFirstAndSurvivesRestart() {
        val a = SavedCameras(ctx)
        a.remember(SavedCamera("DIRECT-AAAA:ILCE-6600", "one", "ILCE-6600", 1))
        a.remember(SavedCamera("DIRECT-BBBB:ILCE-7M4", "two", "", 2))
        a.remember(SavedCamera("DIRECT-AAAA:ILCE-6600", "one-new", "", 3)) // rejoined: moves up, keeps its model
        assertEquals(listOf("DIRECT-AAAA:ILCE-6600", "DIRECT-BBBB:ILCE-7M4"), a.list.value.map { it.ssid })
        assertEquals("one-new", a.list.value[0].password)
        assertEquals("ILCE-6600", a.list.value[0].model)

        val b = SavedCameras(ctx) // a fresh instance reads what was stored
        assertEquals(a.list.value, b.list.value)
        b.forget("DIRECT-AAAA:ILCE-6600")
        assertEquals(listOf("DIRECT-BBBB:ILCE-7M4"), SavedCameras(ctx).list.value.map { it.ssid })
    }

    @Test fun labels() {
        assertEquals("α6600", SavedCamera("DIRECT-x:ILCE-6600", "", "ILCE-6600").label)
        assertEquals("α7M4", SavedCamera("DIRECT-x:ILCE-7M4", "", "").label) // model from the SSID
        assertEquals("ZV-E10", SavedCamera("DIRECT-x", "", "ZV-E10").label)
        assertEquals("QbC4", SavedCamera("DIRECT-QbC4", "", "").label)
    }
}
