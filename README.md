<div align="center">

# 📟 Pixel Dock

**Turn an old Android phone into a tiny desk companion: music, lights, live game FPS, a focus timer and clocks.**

![License: MIT](https://img.shields.io/github/license/hemang-doshi/pixel-dock?color=blue)
![Platform](https://img.shields.io/badge/platform-Android%20%2B%20macOS-3ddc84)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Swift](https://img.shields.io/badge/Swift-collector-F05138?logo=swift&logoColor=white)
![Last commit](https://img.shields.io/github/last-commit/hemang-doshi/pixel-dock)
![Stars](https://img.shields.io/github/stars/hemang-doshi/pixel-dock?style=social)

<img src="docs/media/hero.jpg" alt="Pixel Dock showing live FPS next to a game on a Mac" width="560">

</div>

An old phone sits in a stand on your desk and becomes a little "cyberdeck". Swipe between pages:

| | |
|---|---|
| 🎮 **Live game FPS** | Frame rate, frame-time graph, CPU/GPU/memory and temperature, streamed from your Mac while you play. |
| 🎵 **Spotify controls** | Album art, play/pause, skip, volume. Works with whatever device is playing. |
| 💡 **Smart light** | Brightness, white temperature and colour for a Tuya / Smart Life bulb, straight over your Wi-Fi. |
| 🍅 **Pomodoro timer** | 15 / 25 / 45 / 60 minute focus sessions. |
| 🕒 **Clocks** | Three clock faces, battery ring, and an automatic red night mode. |

<table>
<tr>
<td><img src="docs/media/far-cry-fps.gif" width="270" alt="Far Cry 5 FPS on the dock"><br><sub>Live FPS while gaming</sub></td>
<td><img src="docs/media/fifa-fps.gif" width="270" alt="EA FC FPS on the dock"><br><sub>Works with more games</sub></td>
<td><img src="docs/media/spotify-switch.gif" width="270" alt="Skipping a Spotify song"><br><sub>Spotify controls</sub></td>
</tr>
<tr>
<td><img src="docs/media/light-controls.gif" width="270" alt="Changing the smart light"><br><sub>Light controls</sub></td>
<td><img src="docs/media/swipe-pages.gif" width="270" alt="Swiping between pages"><br><sub>Swipe between pages</sub></td>
<td><img src="docs/media/clocks.gif" width="270" alt="Clock faces"><br><sub>Clocks</sub></td>
</tr>
<tr>
<td><img src="docs/media/pomodoro.gif" width="270" alt="Pomodoro timer"><br><sub>Pomodoro timer</sub></td>
<td><img src="docs/media/plug-in.gif" width="270" alt="Plugging the phone in over USB"><br><sub>Plug it in with a USB cable</sub></td>
<td></td>
</tr>
</table>

## What you need

- 📱 **An old Android phone** (Android 8 or newer). It stays on your desk, so a cracked screen is fine.
- 💻 **A Mac** (Apple Silicon or Intel). The Mac builds the app and sends game stats. Linux/Windows can build the Android app; the game-stats helper is Mac only.
- 🔌 **A USB cable** that carries data (some cheap cables only charge).
- *Optional:* a Spotify account (Premium is needed to control playback), a Tuya / Smart Life smart bulb.

Every extra is optional. Skip a feature and that page simply stays quiet.

## Set it up with your AI agent (easiest)

Open [Claude Code](https://claude.com/claude-code) (or any AI coding agent) in an empty folder and paste this:

```text
Set up Pixel Dock for me. Repo: https://github.com/hemang-doshi/pixel-dock
Clone it, read AGENTS.md, and follow it exactly: check my tools, check my Android phone is connected over USB
(tell me how to turn on USB debugging if it isn't), build and install the app, and run scripts/setup.sh.
I'm not technical: explain each step in plain words and run the verify check after every step.
Ask me for my own Spotify / smart-bulb keys only when needed, put them only in local.properties,
and never commit or print them. At the end, take a screenshot of the phone and show me.
```

Prefer to read along? There's a step-by-step [PDF guide](docs/Pixel-Dock-Setup-Guide.pdf) with pictures. The agent will check your tools, ask you to switch on USB debugging, build the app, put it on the phone and open it.

## Manual setup

**Shortcut:** after step 3, `scripts/setup.sh` does steps 4 and 5 for you with guided prompts (it also works as a checker: `scripts/setup.sh --check`). Full illustrated guide: [PDF](docs/Pixel-Dock-Setup-Guide.pdf).

1. **Install the tools** (once):
   ```bash
   brew install openjdk@17
   brew install --cask android-platform-tools android-commandlinetools
   sdkmanager "platforms;android-35" "build-tools;35.0.0"
   ```
2. **Turn on USB debugging** on the phone: *Settings → About phone → tap **Build number** 7 times*, then *Settings → System → Developer options → **USB debugging** → on*.
3. **Plug the phone in** and tap **Allow** on the "Allow USB debugging?" popup. Check with `adb devices`: you should see your phone listed as `device`.
4. **Get the code and your settings file**:
   ```bash
   git clone https://github.com/hemang-doshi/pixel-dock.git
   cd pixel-dock
   cp local.properties.example local.properties
   ```
   Open `local.properties` and set `sdk.dir` (usually `~/Library/Android/sdk`). The other lines are optional, see [Customise](#customise).
5. **Build, install, launch:**
   ```bash
   scripts/build-install.sh
   ```
   Put the phone on its side in a stand and it becomes the dock.
6. **Live game FPS (optional, Mac):**
   ```bash
   cd collector && ./install-agent.sh
   ```
   This starts a tiny helper at login. The phone finds your Mac on the same Wi-Fi by itself.

## Customise

All personal settings live in `local.properties`, which is git-ignored so your keys never get uploaded.

| Setting | What it does | How to get it |
| --- | --- | --- |
| `spotify.clientId` | Turns on the Music page | Create a free app at [developer.spotify.com](https://developer.spotify.com/dashboard), copy the **Client ID**, add `http://127.0.0.1:8765/callback` as a Redirect URI. No secret needed. |
| `tuya.devId`, `tuya.localKey` | Turns on the Light page | Pair the bulb in the Smart Life app, then read its Device ID and Local Key from a free [Tuya IoT](https://iot.tuya.com) project or with [`tinytuya wizard`](https://github.com/jasonacox/tinytuya). |
| `collector.host`, `collector.port` | Only if the phone can't find your Mac on its own | Your Mac's IP or hostname. |

Want to change how it looks or add a game? See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md). Colours live in `app/src/main/java/dev/pixeldock/ui/DockTheme.kt`, pages in `app/src/main/java/dev/pixeldock/features/`.

## FAQ and troubleshooting

**`adb devices` shows nothing, or says `unauthorized`.** Unplug and re-plug, tap *Allow* on the phone, and try another cable. Charge-only cables don't work.

**Build says it can't find the Android SDK.** Fix the `sdk.dir` line in `local.properties`.

**Music page says it needs to connect.** Add your Client ID, make sure the Redirect URI above is saved on the Spotify dashboard, then tap Connect. Controlling playback needs Spotify Premium.

**Light page says the key looks wrong.** The bulb's local key changes if you re-pair it. Fetch it again.

**The Gaming page says "Mac is quiet".** Start the collector on the Mac (`collector/install-agent.sh`) and launch a supported game. Phone and Mac must be on the same Wi-Fi. FPS comes from the Metal HUD, so it supports Mac games that run with it; Forza Horizon 3, EA FC and Far Cry 5 are built in, and adding another is a few lines.

**Does it need the internet or any account?** Clock and Focus work fully offline. Music needs Spotify; Light talks to your bulb locally, no cloud.

**Is it safe?** Nothing is uploaded. Your keys stay in `local.properties` on your computer and are compiled only into your own copy of the app.

## Licence

[MIT](LICENSE): do what you like, just keep the notice. Fonts and libraries keep their own licences, see [NOTICE.md](NOTICE.md). Not affiliated with Spotify, Tuya, Google, Apple or any game publisher.

If you build one, star the repo and share a photo of your desk. ⭐
