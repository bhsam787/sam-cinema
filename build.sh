#!/bin/bash
# Builds the TV app -> Sam-cinema/SamCinema-<version>.apk (older builds are removed)
set -euo pipefail
cd "$(dirname "$0")"
T="$PWD/.tools"
export JAVA_HOME="$T/jdk/Contents/Home"
export ANDROID_HOME="$T/sdk"
"$T/gradle-8.9/bin/gradle" --no-daemon -q assembleRelease
V=$(grep -oE 'versionName = "[^"]+"' app/build.gradle.kts | cut -d'"' -f2)
rm -f SamCinema*.apk
cp app/build/outputs/apk/release/app-release.apk "SamCinema-$V.apk"
echo "✅ Built: $PWD/SamCinema-$V.apk ($(du -h "SamCinema-$V.apk" | cut -f1))"
