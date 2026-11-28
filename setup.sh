#!/bin/bash
# One-time: downloads Java 17, Gradle and the Android SDK into Sam/.tools (nothing system-wide).
set -euo pipefail
cd "$(dirname "$0")"
T="$PWD/.tools"; mkdir -p "$T"; cd "$T"

if [ ! -d jdk ]; then
  echo "▶ Downloading Java 17…"
  curl -fL -o jdk.tgz "https://api.adoptium.net/v3/binary/latest/17/ga/mac/$( [ "$(uname -m)" = arm64 ] && echo aarch64 || echo x64 )/jdk/hotspot/normal/eclipse"
  mkdir jdk && tar xzf jdk.tgz -C jdk --strip-components=1 && rm jdk.tgz
fi
if [ ! -d gradle-8.9 ]; then
  echo "▶ Downloading Gradle…"
  curl -fL -o gradle.zip https://services.gradle.org/distributions/gradle-8.9-bin.zip && unzip -q gradle.zip && rm gradle.zip
fi
if [ ! -d sdk/cmdline-tools/latest ]; then
  echo "▶ Downloading Android command-line tools…"
  curl -fL -o clt.zip https://dl.google.com/android/repository/commandlinetools-mac-11076708_latest.zip
  mkdir -p sdk/cmdline-tools && unzip -q clt.zip -d sdk/cmdline-tools && mv sdk/cmdline-tools/cmdline-tools sdk/cmdline-tools/latest && rm clt.zip
fi

export JAVA_HOME="$T/jdk/Contents/Home"
SDKM="$T/sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root=$T/sdk"
echo; echo "▶ Google's Android SDK license — please read and type 'y' to accept:"
$SDKM --licenses
$SDKM "platforms;android-35" "build-tools;35.0.0" "platform-tools"
echo "sdk.dir=$T/sdk" > "$T/../local.properties"
echo; echo "✅ Setup done. Now run: ./build.sh"
