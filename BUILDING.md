# Build KTM DashOS from source

This checkout contains the Android app only. It tracks the application code of **0.4.39**; the portable build creates a separate **KTM DashOS Dev** APK, not a byte-for-byte reproduction of the official platform-signed APK.

## Requirements

- Python 3.9 or later and JDK 17 or later. Set `JAVA_HOME` or make `java`, `javac`, and `keytool` available.
- [Android SDK Command-Line Tools](https://developer.android.com/tools/sdkmanager), or Android Studio's SDK Manager.
- Android SDK Platform 35 and Android SDK Build-Tools 35.0.0. No Gradle, external app libraries, or custom ROM source tree are required.
- Android 13 (API 33) or later to install the APK. Optionally install `platform-tools` for `adb`.

In SDK Manager, install those SDK packages, or run:

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
```

Set `ANDROID_HOME` to the SDK directory, or pass its location explicitly with `--sdk`.

## Build and test

From the repository root:

```sh
python3 tools/build.py
python3 tools/build.py --test-only
```

On Windows use `py -3 tools/build.py` instead of `python3 tools/build.py`. For example:

```powershell
py -3 tools/build.py --sdk "$env:LOCALAPPDATA\Android\Sdk"
```

The build runs the included Java tests and produces `build/KTM-DashOS-dev.apk`. It verifies the APK signature and generates a local development signing key the first time; keep that file private and retain it if you want to update your own dev installation. Everything in `build/` is ignored by Git.

Install the output only on a test device, while stationary:

```sh
adb install -r build/KTM-DashOS-dev.apk
```

## Forking and device limitations

- The default development application ID is `it.antoniogiudice.ktm690dash.dev`, so it can coexist with the official app. Use `--app-id com.example.dashos` to give your fork its own Android identity. The Java namespace remains unchanged.
- Demo mode can be used without a motorcycle. On a test device, hold the OBD button and select **Modalit� demo**. Live telemetry requires a compatible Bluetooth Classic OBD adapter and ECU; it is not guaranteed on arbitrary motorcycles.
- Features requiring privileged Android permissions or a modified ROM (for example deep standby integration, Bixby remapping, or system-level boot and power actions) are not guaranteed on stock Android. Building and installing the development APK does not grant those privileges.
- The development APK cannot replace the platform-signed official APK. The build intentionally blocks the official in-app update channel for development packages; rebuild and install your own updates. Official APKs from the [release page](https://github.com/giudiceanto/KTM-Dash/releases) remain separate.
- Keep the original motorcycle instrumentation. Test configuration and installation while stationary.

## Source layout

- `app/src/`: Java dashboard, Bluetooth OBD client, trip statistics, and device integration.
- `app/res/`: Android layouts/styles, icons, and system service declarations.
- `app/AndroidManifest.xml`: authoritative app manifest; the build derives temporary development and Global manifests.
- `tests/`: Java tests, including telemetry and animation logic.
## Global variant for standard Android

The Global APK (`KTMDashOS-<version>-global.apk`) is an ordinary landscape app
for Android 13 and later. Its application ID stays
`it.antoniogiudice.ktm690dash.stock`, preserving continuity with earlier Android
builds signed with the same key. It is not a Home replacement and does not
include the Galaxy-specific device administrator, boot receivers, Bixby
accessibility service or power service. **Nearby devices**
(`BLUETOOTH_CONNECT`) is used for paired Bluetooth Classic OBD adapters.
The official Global APK also has a GitHub updater (Internet access and
Android's per-app permission to request an installation). It only selects
Global assets and checks the package ID, version, digest and signing
certificate before offering installation. Android still requires the user's
confirmation. Neither root nor silent installation is used. Telemetry depends on the adapter
and the motorcycle ECU, and KTM-specific CAN readings are not universal.

Use a persistent private signing key and keep its password out of the
repository and shell command history. With the signing password available in
`DASHOS_STOCK_SIGN_PASS`, run:

```sh
python3 tools/build.py --global --key-store /path/to/your-signing.p12 --key-alias your-key-alias
```

On Windows, maintainers who already have the DPAPI-protected Global signing
pair can use `tools/Build-Global.ps1 -KeyDirectory <private-directory>`.
The maintainer key is not distributed with the source. A fork signed with a
different key cannot update the official installation.
