#!/usr/bin/env bash
# Build, unit-test, install and launch Pixel Dock on the USB-connected phone.
#   scripts/build-install.sh              build + test + install + launch
#   INSTALL=0 scripts/build-install.sh    build + test only
# Needs: JDK 17, the Android SDK (platform-tools for adb), and local.properties (see README).
set -uo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$PATH:$ANDROID_HOME/platform-tools"
TASKS=${TASKS:-":app:assembleDebug :app:testDebugUnitTest"}
LOG="$(mktemp -t pixeldock-build)"

# Retry: flaky networks can corrupt long Gradle downloads.
for i in 1 2 3 4 5; do
  ./gradlew $TASKS --no-daemon -q 2>&1 | tee "$LOG" | grep -E "^e:|error:|FAILED|tests completed" || true
  if ! grep -qE "BUILD FAILED|FAILURE" "$LOG"; then echo "BUILD OK"; break; fi
  if grep -qE "bad_record_mac|Could not (GET|download|resolve)" "$LOG"; then echo "network hiccup, retry $i"; continue; fi
  echo "BUILD FAILED (log: $LOG)"; exit 1
done

if [ "${INSTALL:-1}" = 1 ]; then
  adb install -r app/build/outputs/apk/debug/app-debug.apk && \
  adb shell am start -n dev.pixeldock/.MainActivity
fi
