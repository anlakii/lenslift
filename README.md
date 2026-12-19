# Lenslift

Copy photos from a Sony Alpha camera (designed around the ILCE-6600 / a6600) to an
Android phone over the camera's **Send to Smartphone** Wi-Fi. It works like Imaging
Edge Mobile, and it's a native Android port of the web portal in
[`sony-cli`](../sony-cli) (`sonycli serve`).

In this mode the camera runs its own access point (camera at `192.168.122.1`) with
a UPnP/DLNA media server on port 64321. Lenslift finds it via SSDP, browses its
ContentDirectory, fetches thumbnails, previews and the **originals** (`ORG_*.JPG`,
6000×4000), reads shooting details from the start of each original, and can tell the
camera the transfer is finished (`X_TransferEnd`), just like Imaging Edge Mobile does.

## Use

1. On the camera: **MENU → Network → Send to Smartphone Func. → Send to Smartphone**,
   then **Select on Smartphone** to browse all photos, or **Select on This Device**
   to share only the ones you pick. The camera shows a QR code, an SSID and a password.
2. In Lenslift, tap **Scan QR code** (or enter the SSID and password, or join the
   `DIRECT-xxxx` network in Android's Wi-Fi settings). Android asks you to confirm the
   connection; the phone keeps its mobile data for everything else.
3. Lenslift connects by itself and lists what the camera shares. Tap **Save N new**,
   or select photos (long-press, then tap; long-press again for a range; **Select day**)
   and choose **Save**.

Originals go to `Pictures/Lenslift/<YYYY-MM-DD>/` (videos to `Movies/Lenslift/…`), so
they show up in your gallery. Transfers continue with the screen off (with a progress
notification), and if the camera drops off they resume when it's back.

- **Browse**: grid grouped by day, a full-screen viewer with swipe and pinch zoom,
  the camera's large preview, and shooting details (shutter, aperture, ISO, focal
  length, lens, GPS).
- **Find**: search by name, date, tag, lens or settings (`iso800`, `35mm`, `f2.8`);
  filter by on camera / saved / not saved / favorites / hidden, type, day, date
  range, tag and lens; sort by date, name or size.
- **Manage**: favorites, tags, hiding, share, export a ZIP, delete saved copies
  (never anything on the camera), **Finish transfer on camera**, and **Leave the
  camera's Wi-Fi** to go back to your usual network.

Only originals are saved. If **Send to Smartphone Func. → Sending Target Size** is set
to 2M, the camera offers no originals; those transfers fail unless you turn on
**Settings → Save resized versions**. RAW files are converted to JPEG by the camera in
this mode.

### Permissions

| Permission | Why |
|---|---|
| Devices on the local network (Android 17+) | Talking to the camera at all. Android 17 blocks traffic to devices on the Wi-Fi (the camera at 192.168.122.1, SSDP) until this is allowed; the app asks at launch and shows a banner while it's missing. |
| Nearby Wi-Fi devices (Android 13+), location (Android 10–12) | Joining the camera's Wi-Fi from the app. Not needed if you join it in Wi-Fi settings. |
| Camera | Scanning the QR code. |
| Notifications | Transfer progress. |

## Build

Requires JDK 21 and the Android SDK (platform 37.2).

    ./gradlew :core:test          # protocol, catalog and queue tests against a mock camera
    ./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
    ./gradlew :app:testDebugUnitTest   # Robolectric smoke test: starts the app and visits every screen

The project has two modules:

- `core`: plain Kotlin/JVM, with no Android code. It holds SSDP discovery, UPnP
  device/SOAP/DIDL parsing, ContentDirectory browsing, XPushList, the EXIF reader,
  the catalog, the transfer queue, library filters and ZIP export: a port of
  sony-cli's Go code, tested against a mock camera.
- `app`: the Jetpack Compose UI. It also binds sockets to the camera's Wi-Fi (which
  has no internet, so Android would otherwise route over mobile data), joins the
  network with `WifiNetworkSpecifier`, saves to MediaStore, runs the foreground
  transfer service and scans QR codes with CameraX + ZXing.

## Releases

Pushing a tag `vX.Y.Z` runs `.github/workflows/release.yml`, which tests, builds and
publishes `lenslift-X.Y.Z.apk` on a GitHub release. Without signing secrets the APK is
signed with a throwaway debug key, so an update can't install over the previous
version. To sign with your own key, create one:

    keytool -genkeypair -v -keystore release.jks -alias lenslift -keyalg RSA -keysize 4096 -validity 10000

and add these repository secrets: `LENSLIFT_KEYSTORE_BASE64` (`base64 -w0 release.jks`),
`LENSLIFT_KEYSTORE_PASSWORD`, `LENSLIFT_KEY_ALIAS` and `LENSLIFT_KEY_PASSWORD`. The same
environment variables (with `LENSLIFT_KEYSTORE` pointing at the `.jks` file) sign local
release builds.
