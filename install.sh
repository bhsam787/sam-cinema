#!/bin/bash
# Installs SamCinema.apk on the TV over Wi-Fi/LAN.  Usage: ./install.sh <TV-IP>   e.g. ./install.sh 192.168.0.105
set -euo pipefail
cd "$(dirname "$0")"
ADB="$PWD/.tools/sdk/platform-tools/adb"
TV="${1:?Give the TV IP address, e.g. ./install.sh 192.168.0.105}"
"$ADB" connect "$TV:5555"
echo "If the TV shows 'Allow USB debugging?' choose 'Always allow' then press Enter here."; read -r
"$ADB" -s "$TV:5555" install -r "$(ls -t SamCinema*.apk | head -1)"
"$ADB" -s "$TV:5555" shell monkey -p com.sam.cinema -c android.intent.category.LEANBACK_LAUNCHER 1 >/dev/null 2>&1 || true
echo "✅ Installed and launched on the TV."
