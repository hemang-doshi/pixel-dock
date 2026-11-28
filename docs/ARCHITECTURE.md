# How Pixel Dock works

```
 ┌──────────── Android phone (the dock) ────────────┐        ┌──── Mac ────┐
 │  Kotlin + Jetpack Compose app                     │        │             │
 │   Clock · Focus · Gaming · Music · Light          │        │  collector  │
 │                                                   │◄──────►│  (Swift)    │
 │   Music  ──HTTPS──► Spotify Web API (PKCE)        │  WS    │  game FPS   │
 │   Light  ──TCP 6668──► Tuya bulb on your LAN      │ :8765  │             │
 └───────────────────────────────────────────────────┘        └─────────────┘
```

| Piece | Runs on | What it does |
| --- | --- | --- |
| `app/` | the phone | The whole UI. Standalone: no Mac needed for Clock, Focus, Music or Light. |
| `collector/` | the Mac | Notices which game is running, reads its frame times (Metal HUD log), and publishes one JSON frame per second on `ws://<mac>:8765`, advertised over Bonjour as `_pixeldock._tcp`. |
| USB cable | both | Only used to install the app (`adb`) and to power the phone. |

## Integrations
- **Spotify**: Web API with PKCE sign-in on the phone, no client secret. Tokens are stored in
  EncryptedSharedPreferences. Redirect is the loopback `http://127.0.0.1:8765/callback`. Playback
  control needs Spotify Premium.
- **Smart light**: Tuya protocol 3.5 spoken directly to the bulb over Wi-Fi (UDP discovery, TCP 6668,
  AES-GCM). No cloud at runtime. Needs the bulb's device id and local key once.
- **Live FPS**: the collector reads the Metal HUD log lines of known games (`GameWatcher.swift`,
  `GameModels.kt`) and adds CPU/GPU/memory/thermal numbers. The phone finds the Mac via Bonjour, or
  via `collector.host` in `local.properties`.
- **Focus / Clock / Ambient**: local only (Pomodoro timer, three clock faces, night mode from the light sensor).

## Config and secrets
Everything personal is read at build time from `local.properties` (git-ignored) into `BuildConfig`.
See `local.properties.example`.

## Adding a game
Add a `KnownGame` in `GameModels.kt` and in `collector/Sources/PixelDockCollector/GameWatcher.swift`, and a
log path in `HudFile.swift` if the game writes its own HUD log.
