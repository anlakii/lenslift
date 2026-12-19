package app.lenslift

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32, 36])
class ManifestTest {
    @Test fun declaresWhatJoiningAndScanningNeed() {
        val app = ApplicationProvider.getApplicationContext<LensliftApplication>()
        val declared = app.packageManager
            .getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()
        val needed = listOf(
            Manifest.permission.CHANGE_NETWORK_STATE, // requestNetwork()
            Manifest.permission.ACCESS_NETWORK_STATE, // network callbacks
            Manifest.permission.CHANGE_WIFI_STATE, // WifiNetworkSpecifier
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.CHANGE_WIFI_MULTICAST_STATE, // SSDP
            Manifest.permission.CAMERA, // QR code
            Manifest.permission.INTERNET,
            "android.permission.ACCESS_LOCAL_NETWORK", // Android 17: any traffic to the camera
        ) + if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val missing = needed.filterNot { it in declared }
        assertTrue("missing from the manifest: $missing", missing.isEmpty())
    }
}
