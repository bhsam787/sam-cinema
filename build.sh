#!/bin/bash
# Builds the TV app -> Sam/SamCinema.apk
set -euo pipefail
cd "$(dirname "$0")"
T="$PWD/.tools"
export JAVA_HOME="$T/jdk/Contents/Home"
export ANDROID_HOME="$T/sdk"
"$T/gradle-8.9/bin/gradle" --no-daemon -q assembleRelease
cp app/build/outputs/apk/release/app-release.apk SamCinema.apk
echo "✅ Built: $PWD/SamCinema.apk ($(du -h SamCinema.apk | cut -f1))"
