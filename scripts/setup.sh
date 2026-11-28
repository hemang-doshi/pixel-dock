#!/usr/bin/env bash
# One-shot guided setup for Pixel Dock (macOS). Safe to re-run.
#   scripts/setup.sh            check tools, make local.properties, build, install on the phone
#   scripts/setup.sh --check    only check tools + phone, change nothing
# Secrets you type here are written ONLY to local.properties (git-ignored). Press Enter to skip any of them.
set -uo pipefail
cd "$(dirname "$0")/.."
CHECK_ONLY=0; [ "${1:-}" = "--check" ] && CHECK_ONLY=1
ok(){ printf "  \033[32m✓\033[0m %s\n" "$1"; }
bad(){ printf "  \033[31m✗\033[0m %s\n    fix: %s\n" "$1" "$2"; FAIL=1; }
FAIL=0

echo "1/5 Checking tools"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
[ -x "$JAVA_HOME/bin/java" ] && ok "Java 17 ($JAVA_HOME)" || bad "Java 17 not found" "brew install openjdk@17"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$PATH:$ANDROID_HOME/platform-tools:/opt/homebrew/bin"
command -v adb >/dev/null && ok "adb" || bad "adb not found" "brew install --cask android-platform-tools"
[ -d "$ANDROID_HOME/platforms/android-35" ] && ok "Android SDK platform 35" || \
  bad "Android SDK 35 missing at $ANDROID_HOME" "brew install --cask android-commandlinetools && sdkmanager --sdk_root=$ANDROID_HOME \"platforms;android-35\" \"build-tools;35.0.0\" (or install Android Studio)"
command -v swift >/dev/null && ok "swift (only needed for live game FPS)" || echo "  - swift not found: live game FPS will be skipped (xcode-select --install to add it)"

echo "2/5 Checking the phone"
if command -v adb >/dev/null; then
  adb start-server >/dev/null 2>&1
  STATE=$(adb devices | awk 'NR>1 && $2!="" {print $2}' | head -1)
  case "$STATE" in
    device) ok "phone connected: $(adb shell getprop ro.product.model | tr -d '\r')";;
    unauthorized) bad "phone found but not allowed" "unlock the phone and tap Allow on the 'Allow USB debugging?' popup, then re-run";;
    "") bad "no phone found" "enable Developer options + USB debugging, use a data cable, plug in, re-run";;
    *) bad "phone state: $STATE" "unplug, re-plug and re-run";;
  esac
fi
[ $FAIL = 1 ] && { echo; echo "Fix the ✗ items above, then run scripts/setup.sh again."; exit 1; }
[ $CHECK_ONLY = 1 ] && { echo "All good."; exit 0; }

echo "3/5 Settings (local.properties, never committed)"
if [ ! -f local.properties ]; then
  cp local.properties.example local.properties
  sed -i '' "s|^sdk.dir=.*|sdk.dir=$ANDROID_HOME|" local.properties
  setp(){ # key value
    python3 - "$1" "$2" <<'PY'
import sys,re
k,v=sys.argv[1],sys.argv[2]
p=open("local.properties").read()
p=re.sub(r"^%s=.*$"%re.escape(k),lambda m:"%s=%s"%(k,v),p,flags=re.M)
open("local.properties","w").write(p)
PY
  }
  echo "  Everything below is optional. Press Enter to skip a feature."
  read -r -p "  Spotify Client ID (from developer.spotify.com): " V; [ -n "$V" ] && setp spotify.clientId "$V"
  read -r -p "  Smart bulb device ID (Tuya / Smart Life): " V; [ -n "$V" ] && setp tuya.devId "$V"
  read -r -s -p "  Smart bulb local key (hidden as you type): " V; echo; [ -n "$V" ] && setp tuya.localKey "$V"
  # Remove untouched placeholders so unused features stay cleanly off.
  sed -i '' -e '/=YOUR_/d' local.properties
  ok "wrote local.properties"
else
  ok "local.properties already exists, leaving it alone"
fi

echo "4/5 Building, testing and installing (first run downloads a lot; a few minutes)"
bash scripts/build-install.sh || { echo "Build failed. See AGENTS.md > Troubleshooting."; exit 1; }

echo "5/5 Mac companion (live game FPS)"
if command -v swift >/dev/null; then
  read -r -p "  Install the game-FPS helper so it starts at login? [y/N] " A
  [ "$A" = "y" ] || [ "$A" = "Y" ] && (cd collector && ./install-agent.sh) || echo "  skipped (run collector/install-agent.sh later)"
fi
echo; echo "Done. Pixel Dock should be open on your phone. Put it on its side in a stand."
