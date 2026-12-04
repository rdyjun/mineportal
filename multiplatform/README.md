# MinePortal Compose shell

Mac, Windows, and Android share one Compose UI. The UI calls `PlayPort`. On the JVM that
port is `JvmPlayPort`, which drives the existing Java `PlayModel` and opens Minecraft
with MCProtocolLib on the device. The MinePortal backend is used for Microsoft login,
pairing, and the 7-day server-list code only. A Minecraft host equal to the API host is
rejected before a socket opens.

Module direction is in [ARCHITECTURE.md](ARCHITECTURE.md). The Compose UI does not call
`PlayModel` itself. `play-jvm` is the JVM adapter.

The JavaFX app in `desktop-client/` remains the Mac and Windows installer. Its package
workflow is unchanged.

## Requirements

- JDK 21
- Android SDK 37, build-tools 36, for the APK (`ANDROID_HOME`)
- A Mac with Xcode, later, for the iOS shell

## Desktop (Mac and Windows)

From `multiplatform/`:

```sh
./gradlew :desktopApp:run
```

Servers are stored in `~/.mineportal/servers.json`, same file as the JavaFX app.
`mineportal.dataDir` overrides that directory. Login opens https://mineportal.kr/ in the
system browser. Pairing still arrives on the backend WebSocket.

A distributable for the current OS:

```sh
./gradlew :desktopApp:packageDistributionForCurrentOS
```

macOS produces a DMG, Windows an MSI. Those artifacts are separate from
`MinePortal-mac-arm64.dmg` and `MinePortal-win.zip`.

## Android (Galaxy and other phones)

```sh
./gradlew :androidApp:assembleDebug
```

The APK is `androidApp/build/outputs/apk/debug/androidApp-debug.apk`. Install it with
`adb install -r` that file. The app's private files hold `servers.json`. `mineportal://`
links are delivered to the activity and paired through the backend channel. Game traffic
is the JVM engine inside the app, not an HTTP call to MinePortal.

Minimum Android version is 14 (API 34) because the account channel uses `java.net.http`.

## Tests

```sh
./gradlew :play-jvm:test :shell:jvmTest :desktopApp:test
```

`play-jvm` covers the route guard, the login gate, address rejection, chat length, the
1/2/4 layout, and sync. Each of those has a passing case and a case that must fail.
`desktopApp` clicks 체험하기 and checks that 멀티 without login does not show a saved server.

## iOS

MCProtocolLib cannot be linked into an iOS binary. The iOS app is a separate change and
uses a small Kotlin protocol client for one Java edition, not ViaVersion.
