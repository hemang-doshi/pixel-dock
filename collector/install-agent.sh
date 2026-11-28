#!/usr/bin/env bash
# Installs the Pixel Dock collector as a LaunchAgent: starts at login, restarts if it dies.
#   collector/install-agent.sh            build (release) + install + start
#   collector/install-agent.sh uninstall  stop + remove
# The agent runs the binary in place (.build/release), so the firewall rule you added for that
# path keeps working. Rebuilding changes the binary's signature; macOS may ask to allow it again.
set -euo pipefail
cd "$(dirname "$0")"

LABEL=dev.pixeldock.collector
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
LOG="$HOME/Library/Logs/PixelDockCollector.log"
DOMAIN="gui/$(id -u)"

if [ "${1:-}" = "uninstall" ]; then
  launchctl bootout "$DOMAIN/$LABEL" 2>/dev/null || true
  rm -f "$PLIST"
  echo "removed $LABEL"
  exit 0
fi

swift build -c release
BIN="$(cd .build/release && pwd -P)/PixelDockCollector"

mkdir -p "$HOME/Library/LaunchAgents" "$HOME/Library/Logs"
cat > "$PLIST" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>$LABEL</string>
  <key>ProgramArguments</key><array><string>$BIN</string></array>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>ThrottleInterval</key><integer>10</integer>
  <key>ProcessType</key><string>Background</string>
  <key>StandardOutPath</key><string>$LOG</string>
  <key>StandardErrorPath</key><string>$LOG</string>
</dict>
</plist>
EOF

launchctl bootout "$DOMAIN/$LABEL" 2>/dev/null || true
launchctl bootstrap "$DOMAIN" "$PLIST"
echo "installed $LABEL → $BIN"
echo "log: $LOG"
