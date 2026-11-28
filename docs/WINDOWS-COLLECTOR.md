# Live game FPS on Windows: status and porting brief

**Status: not available yet.** The phone app is cross-platform, but the *collector* (the small program that
tells the phone which game is running and its FPS) is written for macOS only. Everything else
(Clock, Focus/Pomodoro, Spotify, Light) works with a Windows-built app.

## Why the collector is Mac-only today
`collector/` is Swift and leans on macOS-only pieces:
| Mac piece | Used for | Windows equivalent to use when porting |
| --- | --- | --- |
| Apple Metal Performance HUD log (`/usr/bin/log`, game log files) | per-frame times / FPS | **PresentMon** (CSV/ETW frame times; Intel's open-source tool), or MSI Afterburner/RTSS shared memory |
| `NSWorkspace`, `ps` | which game is running / in front | `psutil` (Python) or `Get-Process`, plus `GetForegroundWindow` for "playing vs paused" |
| `ioreg` IOAccelerator | GPU load | `nvidia-smi --query-gpu=utilization.gpu,memory.used` (NVIDIA), or Windows "GPU Engine" performance counters (any GPU) |
| `CoreGraphics` window list, `IOKit` HID | "is the controller/window active" | optional; skip or use XInput |
| `Network.framework` + Bonjour | WebSocket server + discovery | Python `websockets` + `zeroconf`, or Node `ws` + `bonjour-service` |
| `launchd` LaunchAgent (`install-agent.sh`) | start at login | Task Scheduler, or a Startup-folder shortcut |
The macOS-specific game list (Wine/CrossOver/NXNative bundle ids) is also Mac-specific.

## The protocol (what a Windows collector must speak)
The phone connects to `ws://<pc-ip>:8765/` and reads **one JSON text message per second**.
It finds the PC by Bonjour/mDNS service type `_pixeldock._tcp` on port 8765, or you can pin the address
with `collector.host` / `collector.port` in `local.properties` (then rebuild/reinstall).

```json
{"game":"Some Game","bundleId":"any-unique-id","state":"playing","fps":59.8,
 "frameTimes":[16.7,16.6,16.8],"gpuTimes":[9.1,9.0],"gpuFrameMs":9.1,
 "gpuMemMB":812,"memMB":2310,"thermal":"nominal","cpu":31.2,"gpu":44,
 "sessionSeconds":412,"iconPngBase64":"<optional PNG>"}
```
- No game running: send `{"game":null}`.
- `state` is `"playing"` or `"paused"` (game running but another window in front).
- Only `game` is required; every other field may be missing or `null`.
- `frameTimes`/`gpuTimes` are this second's per-frame milliseconds; `thermal` is `nominal|fair|serious|critical`.
- Reference implementation: `collector/Sources/PixelDockCollector/main.swift` (`--demo` streams a fake game).
- Phone-side parser: `app/src/main/java/dev/pixeldock/features/gaming/GameModels.kt`.

## Quick way to test the phone with no real game
Run any WebSocket server on the PC that sends the JSON above once a second, set `collector.host` to the PC's
IP in `local.properties`, rebuild, and the Gaming page will show it.

## Suggested port (for an AI agent)
Write a small Python or Node program in `collector-windows/`: PresentMon for FPS of the foreground game,
`psutil` for CPU, `nvidia-smi` for GPU, a WebSocket server on 8765, mDNS advertise `_pixeldock._tcp`,
a Task Scheduler entry to start it at login. Add a `windows` section to the README when it works.
Allow the program through Windows Defender Firewall (private networks) so the phone can reach it.
