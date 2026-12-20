<p align="center"><img src="docs/icon.png" width="128" alt="Lenslift icon: an aperture iris with an up arrow"></p>

<h1 align="center">Lenslift</h1>

<p align="center">Photos from your Sony camera, straight to your phone. No cable, no cloud.</p>

<p align="center">
  <img src="docs/screenshots/welcome.png" width="200" alt="Welcome screen with Quick connect">
  <img src="docs/screenshots/library.png" width="200" alt="Library grouped by day">
  <img src="docs/screenshots/details.png" width="200" alt="Photo with shooting details">
  <img src="docs/screenshots/filters.png" width="200" alt="Filters and sorting">
</p>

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
   connection; the phone keeps its mobile data for everything else. Once the camera
   answers, Lenslift remembers it: next time, **Quick connect** rejoins with one tap
   (saved cameras can be forgotten in the connect dialog, and are left out of backups).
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

<p align="center">
  <img src="docs/screenshots/selection.png" width="200" alt="Selecting a day of photos">
  <img src="docs/screenshots/viewer.png" width="200" alt="Full-screen viewer">
  <img src="docs/screenshots/transfers.png" width="200" alt="Transfers">
</p>

## Build

Requires JDK 21 and the Android SDK (platform 37.2).

    ./gradlew :core:test          # protocol, catalog and queue tests against a mock camera
    ./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
    ./gradlew :app:testDebugUnitTest   # Robolectric tests; screenshots land in app/build/screenshots

The project has two modules:

- `core`: plain Kotlin/JVM, with no Android code. It holds SSDP discovery, UPnP
  device/SOAP/DIDL parsing, ContentDirectory browsing, XPushList, the EXIF reader,
  the catalog, the transfer queue, library filters and ZIP export: a port of
  sony-cli's Go code, tested against a mock camera.
- `app`: the Jetpack Compose UI. It also binds sockets to the camera's Wi-Fi (which
  has no internet, so Android would otherwise route over mobile data), joins the
  network with `WifiNetworkSpecifier`, saves to MediaStore, runs the foreground
  transfer service and scans QR codes with CameraX + ZXing.

### Design

The icon and the in-app mark are drawn by `tools/logo.py` (an aperture iris whose
hexagonal opening holds an up arrow, in the "golden hour" gradient the app uses),
which writes the adaptive, monochrome and UI drawables plus `docs/*.svg`:

    uv run --with shapely tools/logo.py

The type is [Manrope](https://github.com/googlefonts/manrope) (SIL Open Font License,
see `licenses/Manrope-OFL.txt`). The screenshots above come from `ScreenshotTest`.

## Releases

Pushing a tag `vX.Y.Z` (or `X.Y.Z`) runs `.github/workflows/release.yml`, which tests,
builds and publishes `lenslift-X.Y.Z.apk` on a GitHub release; running the workflow by
hand from the Actions tab builds the APK as an artifact without publishing. The version
code follows from the version name (1.2.3 → 10203), so updates install in order. Without signing secrets the APK is
signed with a throwaway debug key, so an update can't install over the previous
version. To sign with your own key, create one:

    keytool -genkeypair -v -keystore release.jks -alias lenslift -keyalg RSA -keysize 4096 -validity 10000

and add these repository secrets: `LENSLIFT_KEYSTORE_BASE64` (`base64 -w0 release.jks`),
`LENSLIFT_KEYSTORE_PASSWORD`, `LENSLIFT_KEY_ALIAS` and `LENSLIFT_KEY_PASSWORD`. The same
environment variables (with `LENSLIFT_KEYSTORE` pointing at the `.jks` file) sign local
release builds.
