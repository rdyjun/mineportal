# MinePortal desktop

Windows and Apple Silicon macOS GUI application. Play runs in the app: the server
list, 1/2/4 chat panes, and Minecraft protocol sessions stay on this PC. Demo worlds
and saved servers both connect directly. The app does not open those sockets because
a page asked it to. Microsoft login still uses a MinePortal page so the client secret
stays on the server. After the account token arrives, chat does not go through the
backend.

Pairing uses the existing short-lived backend code. The login page sends it through
WebEngine's status event; the app accepts it only from the exact MinePortal
origin. No privileged Java object is exposed to page scripts. Device credentials
remain in `~/.mineportal/device.json`, the real-server list in
`~/.mineportal/servers.json`, and Minecraft credentials stay in memory. Home shows
Try it and Multi together. Try it opens without an account. Multi asks for login,
then opens the saved list. Sync uploads that list for one week and returns a
12-character code. Another device types the code, then merges or replaces.
Demo
addresses come from `MINEPORTAL_DEMO_SERVERS` or the bundled
`demo-servers.properties`. The default names are the internal demo hosts, so a
release that should reach the public demo worlds needs public addresses there.

## Build and run

Use JDK 21. JavaFX 21 native libraries are selected for the build machine's OS
and architecture; build each distribution on its target platform.

```sh
bash gradlew test shadowJar spotlessCheck
java -jar build/libs/mineportal-client.jar
```

`--headless` preserves the background-agent mode for web pairing and CI smoke
tests. Windows registers `mineportal://` with the installed launcher. In-app
pairing on macOS needs no OS protocol registration.

`.github/workflows/desktop-package.yml` builds Windows ZIP and Apple Silicon DMG
artifacts with their own Java runtime, including `jdk.naming.dns` for Minecraft SRV
lookups, so users do not install Java separately.
Mac downloads use `MinePortal-mac-arm64.dmg`; Windows uses `MinePortal-win.zip`.
The Compose shell in `multiplatform/` calls this same play model on desktop and Android.
These JavaFX installers stay the Mac and Windows packages.
The website and installers must be released together: do not deploy the download
links until the matching release assets are available. Mac Intel is not a
supported installer target yet; browser user agents cannot reliably distinguish
Intel Macs from Apple Silicon Macs.

## Release validation

Run the shared protocol tests, `node --test client/downloads.test.cjs`, launch
the packaged app, complete Microsoft login and pairing, check server connect,
received chat, disconnect, close/reopen, and network recovery on both platforms.
Verify M1 DMG installation and the production asset URLs before release.
Distributable macOS builds still require Developer ID signing and notarization;
local unsigned packages are development artifacts.

For isolated validation, `-Dmineportal.dataDir=/absolute/test/directory` places device
and instance files outside the user's regular `~/.mineportal` directory. Do not copy
these credential files into reports or source control.
