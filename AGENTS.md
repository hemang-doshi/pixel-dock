# Instructions for AI agents: set up Pixel Dock end to end

Goal: the person's old Android phone, plugged into their computer (Mac or Windows) by USB, runs the Pixel Dock app.
They are probably **not an engineer**. Do the work for them, explain in plain words, and run each
**Verify** line before moving on. If a verify fails, jump to *Common failures* below.

## Ground rules
- **Secrets**: never write real keys into any tracked file, log, commit or chat message. They go only in
  `local.properties` (git-ignored). Ask the person for their own values; never invent or reuse any.
- Ask before: installing system software, pushing/publishing anything, or deleting files.
- Do not commit `local.properties`. Do not `git push` unless asked.
- Features without a key (Spotify, smart bulb) simply stay off; that's fine.

## Step 0: detect the operating system, then follow the matching path
Run `uname -s` (macOS prints `Darwin`) or, on Windows PowerShell, `$env:OS` (prints `Windows_NT`).
Tell the person which one you found. Steps 2, 3 and 7-8 (phone side) are the same on both.

| Feature | macOS | Windows |
| --- | --- | --- |
| Android app (Clock, Focus, Spotify, Light) | yes | yes (same app, built on Windows) |
| Live game FPS companion (`collector/`) | **yes** | **not yet**: it is Swift/macOS-only. See `docs/WINDOWS-COLLECTOR.md` for the porting brief |
| Guided script | `scripts/setup.sh` | `scripts/setup.ps1` (written for Windows, **not yet tested on a real PC**) |

Do not claim live FPS works on Windows. If the person on Windows wants it, offer to port the collector
following `docs/WINDOWS-COLLECTOR.md` (protocol is a simple one-JSON-per-second WebSocket), as a separate task after the app works.

## Fast path (preferred)
- **macOS:** `scripts/setup.sh` (use `--check` to only test tools + phone).
- **Windows:** `powershell -ExecutionPolicy Bypass -File scripts\setup.ps1` (use `-Check` to only test).
It checks tools and the phone, prompts for optional keys (hidden input for the bulb key), builds and installs, and stops
with a fix hint at the first problem. If it can't run, do the steps by hand:

## Steps
1. **Tools**  
   *macOS:* `brew install openjdk@17` · `brew install --cask android-platform-tools android-commandlinetools` ·
   `sdkmanager --sdk_root="$HOME/Library/Android/sdk" "platforms;android-35" "build-tools;35.0.0"`  
   *Windows (PowerShell):* `winget install Microsoft.OpenJDK.17` · `winget install Google.PlatformTools` · Android SDK: install Android Studio
   (`winget install Google.AndroidStudio`), open it once so it installs the SDK, then in SDK Manager tick **Android 15 (API 35)**.
   Open a new PowerShell afterwards so PATH updates.  
   Verify: `java -version` prints 17 (mac: `/opt/homebrew/opt/openjdk@17/bin/java -version`); `adb version` works;
   the SDK folder (`~/Library/Android/sdk` or `%LOCALAPPDATA%\Android\Sdk`) has `platforms/android-35`.
2. **Phone: USB debugging** (the person does this on the phone; tell them exactly):
   Settings → About phone → tap **Build number** 7 times → Settings → System → Developer options → **USB debugging** on.
3. **Plug in** with a data cable. Phone shows "Allow USB debugging?" → tap **Allow** (tick "Always allow").  
   Verify: `adb devices` shows the phone with state `device` (not `unauthorized`, not empty).
   *Windows only:* if nothing shows, install the phone maker's USB driver (or the Google USB driver) and try another port/cable.
4. **Settings**: `cp local.properties.example local.properties` (Windows: `Copy-Item`), set `sdk.dir` to the absolute SDK path
   (on Windows use forward slashes, e.g. `C:/Users/NAME/AppData/Local/Android/Sdk`).  
   Ask for, and set only what they have (all optional):
   - `spotify.clientId`: free app at developer.spotify.com/dashboard; add Redirect URI `http://127.0.0.1:8765/callback`; Premium needed for playback control.
   - `tuya.devId`, `tuya.localKey`: Tuya/Smart Life bulb. Pair it in Smart Life, then read Device ID + Local Key from a free iot.tuya.com project or `tinytuya wizard`.
   - `collector.host` / `collector.port`: leave out unless auto-discovery fails.
   Delete untouched `YOUR_...` placeholder lines.  
   Verify: no line contains `YOUR_` and `git status --short` does **not** list `local.properties`.
5. **Build, test, install, launch**: macOS `scripts/build-install.sh`; Windows `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest`
   then `adb install -r app\build\outputs\apk\debug\app-debug.apk` and `adb shell am start -n dev.pixeldock/.MainActivity`.  
   Verify: build ends successfully and the launch prints `Starting: Intent ... dev.pixeldock/.MainActivity`.
6. **Mac companion (macOS only, optional, live game FPS)**: `cd collector && ./install-agent.sh` (needs Xcode command line tools: `xcode-select --install`).  
   Verify: `launchctl print gui/$(id -u)/dev.pixeldock.collector | head -3` shows the job; log at `~/Library/Logs/PixelDockCollector.log`
   says "Pixel Dock collector running". Allow the macOS firewall prompt if it appears.  
   **Windows: skip this step** (see Step 0).
7. **First-run checks** (show the person a screenshot: `adb exec-out screencap -p > pixeldock.png`; on Windows PowerShell use `cmd /c "adb exec-out screencap -p > pixeldock.png"`):
   - Clock page shows time; swipe between pages works.
   - Focus: start a 25:00 timer.
   - Music: tap Connect, approve in the browser, track + controls appear (needs Spotify open somewhere).
   - Light: shows the bulb as online and brightness changes the bulb.
   - Gaming: "Mac is quiet" until a supported game is running with the collector on (always the case on Windows today).
   Then tell them to rotate the phone to landscape and put it in a stand.

## Common failures
| Symptom | Fix |
| --- | --- |
| `adb devices` empty | Different/data-capable cable; re-plug; confirm USB debugging is on; on the phone pull down notifications → USB mode → "File transfer". |
| `unauthorized` | Unlock phone, tap Allow on the popup. If no popup: Developer options → Revoke USB debugging authorisations, re-plug. |
| `SDK location not found` | `sdk.dir` in `local.properties` must be an absolute path (forward slashes on Windows). |
| `Unsupported class file` / Java errors | Use JDK 17: mac `export JAVA_HOME=/opt/homebrew/opt/openjdk@17`; Windows set `JAVA_HOME` to the JDK 17 folder. |
| Windows: `adb` not recognised | Open a new PowerShell after installing; or add `%LOCALAPPDATA%\Android\Sdk\platform-tools` to PATH. |
| Windows: script blocked | Run with `powershell -ExecutionPolicy Bypass -File scripts\setup.ps1`. |
| Gradle download errors / `bad_record_mac` | Network hiccup; `scripts/build-install.sh` retries 5×, just re-run. |
| `INSTALL_FAILED_*` | `adb uninstall dev.pixeldock` then re-run; free storage on the phone. |
| Spotify "INVALID_CLIENT / redirect" | Redirect URI on the Spotify dashboard must be exactly `http://127.0.0.1:8765/callback`. |
| Light says key looks wrong / offline | Local key changes when the bulb is re-paired: fetch it again. Phone and bulb must share the Wi-Fi (2.4 GHz). |
| Gaming stuck on "Mac is quiet" | Collector not running (step 6), different Wi-Fi, or the game isn't one of the built-in ones. |

## Layout
- `app/`: Android app (Kotlin, Jetpack Compose). Pages in `app/src/main/java/dev/pixeldock/features/`.
- `collector/`: Swift program for the Mac that streams game FPS over a WebSocket (:8765, Bonjour `_pixeldock._tcp`).
- `scripts/setup.sh` (macOS) / `scripts/setup.ps1` (Windows) guided setup · `scripts/build-install.sh` mac build/test/install.
- `docs/WINDOWS-COLLECTOR.md` why live FPS is Mac-only and how to port it.
- `docs/ARCHITECTURE.md` how it fits together · `docs/Pixel-Dock-Setup-Guide.pdf` plain-English guide for humans.
