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
- A Mac with Xcode, for the iOS simulator framework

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
./gradlew :play-jvm:test :shell:jvmTest :desktopApp:test :native:jvmTest
```

`play-jvm` covers the route guard, the login gate, address rejection, chat length, the
1/2/4 layout, and sync. `:native:jvmTest` covers protocol 767: status accept versus a
truncated packet, chat versus command ids, online session join versus a blank token, and
the API host being refused before a socket. Each of those has a passing case and a case
that must fail. `desktopApp` clicks 체험하기 and checks that 멀티 without login does not
show a saved server.

## iOS (iPhone)

MCProtocolLib cannot be linked into an iOS binary. The iPhone build speaks **Java Edition
1.21 and 1.21.1 only (protocol 767)** from the phone itself. It does not carry ViaVersion, so
26.1 and the older versions that Mac, Windows, and Android reach through MCProtocolLib are
outside this client. A server whose status ping is not protocol 767 is refused before login.

What the phone can do on a 1.21.1 server:

- Online mode. The Microsoft token still arrives from `wss://mineportal.kr/app-ws`. The
  session join goes to `https://sessionserver.mojang.com`, not to MinePortal. A blank token
  never calls that URL.
- Chat receive (system chat), unsigned chat send, and unsigned commands (`/say hi` is packet
  `0x04` without the slash). Servers with `enforce-secure-profile=true` can drop unsigned chat.
- Keep-alive and teleport confirm, so the server keeps the player connected. During
  configuration the phone answers keep-alive as packet `0x04`, known packs as packet
  `0x07` with an empty list, and an added resource pack (`0x09`) as packet `0x06` with
  result SUCCESSFULLY_LOADED. A 1.21.1 server waits for those before play. The phone does
  not download the pack. Chunks, movement, and the world are not drawn. System chat and
  kick text read a literal `text` field, or the last `with` argument of a translatable
  component. Signing out closes the game socket, and so does a play disconnect.
- The same home, 체험하기, login-gated 멀티, local `servers.json`, and 7-day sync code.
  Sync bodies are names and addresses only.

On a Mac with Xcode:

```sh
cd multiplatform
./gradlew :shell:linkDebugFrameworkIosSimulatorArm64
```

The static framework is under
`shell/build/bin/iosSimulatorArm64/debugFramework/MinePortalShell.framework`. Embed it in an
Xcode app whose entry calls `MainViewControllerKt.MainViewController()`. The app target needs
the URL scheme `mineportal` and, for a server on the local network,
`NSLocalNetworkUsageDescription`. Signing stays in Xcode; this repo does not store a team id
or a provisioning profile. Game sockets are raw TCP from the phone. The MinePortal host is
rejected before DNS.
