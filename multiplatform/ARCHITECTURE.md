# Module boundaries

Minecraft traffic stays on the device. The MinePortal backend is Microsoft login, pairing,
and the 7-day server-list code.

```mermaid
flowchart TD
  shared["shared Java<br/>ServerAddress, ServerListMerge, PlayLimits, ShareCode"]
  desktop["desktop-client<br/>JavaFX and PlayModel"]
  server["server<br/>login, pairing, share"]
  engine["engine<br/>PlayModel compiled for Compose"]
  playjvm["play-jvm<br/>JvmPlayPort"]
  shell["shell commonMain<br/>Compose UI"]
  apps["desktopApp and androidApp"]

  desktop --> shared
  server --> shared
  engine --> shared
  engine --> desktop
  playjvm --> engine
  playjvm --> shell
  apps --> playjvm
  apps --> shell
```

Arrows point at the module that is used. `shell` does not import `com.mineportal.play` or
open a socket. `engine` compiles the desktop and shared Java sources. It does not depend on
`shell`. `play-jvm` is the only Compose module that may call `PlayModel`.

`ServerListMerge.MAX_SHARED_SERVERS` (40) is the share upload cap. A device list is not
limited to that count. `PlayLimits.MAX_CHAT` (256) is the chat cap for the desktop model and
the web chat route.

## iOS

`:native` speaks protocol 767. `shell` `iosMain` is the only source set that depends on it.
`commonMain` does not. `:native` does not depend on `shell`, `engine`, or the Java `shared`
sources, because MCProtocolLib cannot be linked into an iOS binary. `PlayRules` repeats the
Java limits, and `RulesAgreeTest` fails when the two copies disagree. A device list on the
phone is also not capped at `MAX_SHARED_SERVERS`.
