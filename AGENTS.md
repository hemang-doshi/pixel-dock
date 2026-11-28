# Instructions for AI agents setting up Pixel Dock

You are helping a person turn a spare Android phone into a desk dock. They are probably not an
engineer: do the work for them, explain in plain words, and ask before anything irreversible.

## Ground rules
- Never put secrets in git, in logs, or in chat. Keys live only in `local.properties` (git-ignored).
- Ask the person for their own values; never invent or reuse someone else's keys.
- Do not push, publish or share anything unless they ask.

## Steps
1. **Check tools** (macOS): `java -version` (needs 17; `brew install openjdk@17`), `adb version`
   (`brew install --cask android-platform-tools`), and the Android SDK (`brew install --cask android-commandlinetools`,
   then `sdkmanager "platforms;android-35" "build-tools;35.0.0"`). Only for live game FPS: `swift --version`.
2. **Phone**: tell the person to enable Developer options (tap Build number 7 times), turn on **USB debugging**,
   plug in the cable and tap **Allow** on the phone. Confirm `adb devices` lists it as `device` (not `unauthorized`).
3. **Config**: `cp local.properties.example local.properties`. Set `sdk.dir`. Features are optional; leave a
   key out and that page simply stays off. Ask the person for:
   - Spotify Client ID (developer.spotify.com, new app, add redirect URI `http://127.0.0.1:8765/callback`)
   - Smart bulb `tuya.devId` and `tuya.localKey` (Tuya / Smart Life bulbs only; see README "Smart light")
4. **Build + install + launch**: `scripts/build-install.sh` (runs unit tests, then installs over USB).
5. **Live FPS (optional)**: `cd collector && ./install-agent.sh`, then start a game with the Metal HUD on
   (`MTL_HUD_ENABLED=1`). The phone finds the Mac over Wi-Fi by itself.
6. **Verify**: screenshot the phone with `adb exec-out screencap -p > shot.png` and show the person.

## Layout
- `app/`: the Android app (Kotlin + Jetpack Compose). Pages: Clock, Focus (Pomodoro), Gaming, Music, Light.
- `collector/`: tiny Swift program for the Mac that streams game FPS to the phone over a WebSocket.
- `scripts/build-install.sh`: one-shot build/test/install.
- `docs/ARCHITECTURE.md`: how the pieces talk.

## Troubleshooting
- `adb devices` empty or `unauthorized`: re-plug, re-accept the prompt, try another cable (some are charge-only).
- Build says SDK not found: fix `sdk.dir` in `local.properties`.
- Bulb says "key looks wrong": the localKey rotates when the bulb is re-paired; fetch it again.
