# Sam Cinema — Android TV app for DhakaFlix (172.16.50.x)

A Netflix-style app that streams directly from the DhakaFlix servers on your ISP network.

## Build (on the Mac, once)
```bash
cd ~/Experiment/Sam
./setup.sh     # downloads Java + Android SDK into Sam/.tools, asks you to accept Google's SDK license
./build.sh     # creates Sam/SamCinema.apk
```

## Install on the TV
The TV must be **on** and on the network for installing (it doesn't need to be on while building).

1. TV: Settings → Device Preferences → About → click **Build** 7 times (enables Developer options).
2. TV: Settings → Device Preferences → Developer options → turn on **USB debugging** / **Network debugging**.
3. TV: Settings → Network → find the TV's IP address (e.g. 192.168.0.105).
4. Mac: `./install.sh 192.168.0.105`, then choose **Always allow** on the TV.

Your Mac sits on the second router. If `adb connect` can't reach the TV, copy `SamCinema.apk` to a USB stick
and open it on the TV with a file manager (allow "Install unknown apps" for that file manager).

## Features
- Home: featured banner, Continue Watching, My List, rows for every DhakaFlix category
- Search across all servers, browse by year, sort Newest / A–Z
- Detail page with seasons and episodes, Resume / Start over, watched marks
- Player (libVLC): MKV/MP4/AVI, HEVC, AC3/DTS, dual audio, embedded subtitles, speed, picture size
- Remote: OK = pause/play, ◀ ▶ = seek 10s (hold to go faster), ▲ ▼ = controls, auto-next episode
- Online subtitles (OpenSubtitles, no login): any language incl. Bangla, matched by file fingerprint first,
  timing (delay) and size adjust. Subtitle files sit in the cache and are deleted when the video closes.

## Storage
Nothing is downloaded to the TV: videos stream, posters are kept in memory only, subtitles are deleted after playback.
The app itself is ~60 MB (it carries the VLC engine for 32- and 64-bit TVs).

## Releasing updates (friends get them in the app)
Sam Cinema 1.5+ checks this repo's latest GitHub Release when it opens and offers **Update now**,
then Android's own **Install** screen. The first time, Android asks to allow Sam Cinema to install apps.

One-time setup on the Mac:
1. github.com → Settings → Developer settings → Personal access tokens → **Fine-grained tokens** → Generate.
   Repository access: **Only select repositories → sam-cinema**. Permissions: **Contents → Read and write**.
2. Save it in the Mac's Keychain (it asks you to paste the token):
   `security add-generic-password -a sam-cinema -s github-token -w`

Every release (after committing your changes):
```bash
./release.sh        # raises the version (1.5 -> 1.6), shows the notes, press Enter
./release.sh 2.0    # same, but you choose the version name
```
It drafts `release-notes.md` from your commit messages (press `e` to edit them; friends see this text),
commits and pushes the version change, builds, publishes the GitHub Release and checks that it downloads.

Releases are public (the repo is public). Only someone with your token can publish one, and Android
only installs an update signed with the same key as the app already on the TV.
