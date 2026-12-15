# Sam Cinema: notes for Claude agents

Sam Cinema is an Android TV app (also works on phones) that streams movies and series from the
**DhakaFlix** h5ai file servers (`http://172.16.50.x/DHAKA-FLIX-xx/…`). These servers can only be
reached on BDIX ISP networks, and are not reachable from cloud machines. The owner shares the app
with friends, who update it through the in-app updater, which reads GitHub Releases.

## Goal

A **free, Netflix-like way to watch DhakaFlix on a TV**, for the owner and a small group of friends
who are not technical:
- **TV first, remote first.** Everything must work with a D-pad remote on a weak Android TV. Phone/touch
  support is a bonus and must never make the TV experience worse.
- **Every file just plays.** Movies on DhakaFlix are messy (MKV re-muxes, HEVC, AC3/DTS, dual audio).
  Play, seek, resume and audio must work for all of them. Playback bugs are the top priority.
- **Light.** Small APK (~5 MB), little memory, nothing saved to the TV except settings and progress.
- **Zero-effort updates for friends.** They install once by hand. After that the app updates itself from
  GitHub Releases. Never break that path (signing key, `update.json` format, URL, versionCode).
- **Releasing should be one command** for the owner: `./release.sh`.

The typical session: the owner reports a bug or asks for a feature (often with a movie name as the
example), you fix it, build, (with permission) test on the TV, then release when the owner says "release it".

## Basics

- Repo: https://github.com/bhsam787/sam-cinema (**public**, so never commit secrets)
- Package `com.sam.cinema`, minSdk 23, target 34, Kotlin + Jetpack Compose (`androidx.tv:tv-material`)
- Player: **Media3 / ExoPlayer 1.9.0** + Jellyfin FFmpeg audio decoder. (README still says libVLC / ~60 MB,
  which is out of date. The APK is about 5 MB.)

## Rules from the owner

- **The owner's TV is read-only unless the owner says otherwise in the current conversation.** No key
  presses, taps, installs, force-stops, settings changes or `adb reverse` without explicit permission.
  Reading (`dumpsys`, `logcat -d`, `screencap`, `uiautomator dump`) is fine once connected.
- Don't commit or push unless asked. The owner usually commits and pushes themselves.
- Never ask for the GitHub token in chat. It lives in the macOS Keychain (see Releasing). Don't
  read the Git Credential Manager / osxkeychain git credential.
- Keep the app light. The TV is weak (see below). Avoid heavy dependencies.
- The owner writes in mixed English and Bengali. Reply in plain, simple English.

## Build

Everything runs from local tools in `.tools/` (JDK, Android SDK, Gradle 8.9). There is no global java,
gradle or adb.

```bash
./setup.sh      # once: downloads .tools/
./build.sh      # -> SamCinema-<versionName>.apk in repo root (release build, minified, signed)
```

Signing: `signing/sam-cinema.keystore` (password `android`, alias `androiddebugkey`) is committed on
purpose, so every build installs over older ones. The owner accepted that it is public. **Never change
the key**, or every friend would have to uninstall (and lose their history) to update.

## How to release a new version (friends get it automatically)

One-time setup (already done on the owner's Mac): a fine-grained GitHub token (repo `sam-cinema`,
Contents: Read and write) is saved in Keychain as `-a sam-cinema -s github-token`.
Check it without printing it: `security find-generic-password -a sam-cinema -s github-token -w | cut -c1-11`
should print `github_pat_`.

**The owner's way:** commit and push the changes, then run `./release.sh` and press Enter. That's all.
- It raises the version on its own (versionCode = live + 1, versionName 1.5 → 1.6; `./release.sh 2.0` picks a name).
- If `release-notes.md` still holds the last release's notes, it drafts new ones from the commit
  subjects since the last tag (`-- app` only), shows them, and offers `e` to edit them in nano.
- It commits `app/build.gradle.kts` and `release-notes.md` as "Release X" and **pushes**, then builds,
  creates tag `v<versionName>` and the Release, uploads `SamCinema-<ver>.apk` and then `update.json`
  (version, apk URL, size, sha256, notes), and finally checks that the download works the way friends' apps do.
- It refuses to run if the version or tag already exists, or if the push fails.

**When the owner says "release it" to you:**
1. Make sure the app changes are committed (ask the owner, or commit them if they asked you to).
2. Write `release-notes.md` yourself: 2–6 short `- ` lines for **non-technical friends** ("Forward now
   works in all movies"), not commit messages.
3. Run `./release.sh --yes` (no prompts; it refuses to run with uncommitted app changes). It
   commits the version bump and notes and pushes them, which the owner approved by saying "release it".
4. Report the release link and whether the final download check passed.

Manual check, if needed:
   ```bash
   curl -sL https://github.com/bhsam787/sam-cinema/releases/latest/download/update.json
   # then download the "apk" URL in it and compare `shasum -a 256` with "sha256"
   ```
   Right after a release GitHub can serve a cached 404 for a few minutes, so retry before you assume it's broken.

**Don't release from the GitHub web page by hand.** The `update.json` apk URL must match the tag
exactly. A manual release once got tag `v15` instead of `v1.5` and the download returned 404 until the
tag was fixed through the API.

The app fetches `…/releases/latest/download/update.json`, which is the CDN, not the API, so there is no 60/h rate limit.
Code: `data/Updater.kt` (check, download with SHA-256 check, FileProvider install) and
`ui/UpdatePrompt.kt` (auto-check 3 s after start, "Updates" button on home, dialogs).
Versions before 1.5 have no updater, so friends on those versions must install 1.5 by hand once
(`SamCinema-<ver>-for-friend.zip` = APK + `HOW-TO-INSTALL-ON-SONY-TV.txt` as HOW-TO-INSTALL.txt).

## Code map (`app/src/main/java/`)

| Path | What |
|---|---|
| `com/sam/cinema/data/Server.kt` | DhakaFlix servers, categories (`Catalog`), h5ai listing parser. `keepOrder` categories (IMDb Top 250) are sorted by rank (`inRankOrder`, `rankOf`) |
| `data/Titles.kt` | Cleans folder names into titles, year, quality. `rank()` / `withoutRank()` handle `"083 Name"` and `"1. Name"` |
| `data/Store.kt` | SharedPreferences: progress/resume, Continue Watching, My List |
| `data/SearchIndex.kt`, `Ratings.kt`, `Subtitles.kt` | Search, IMDb/RT ratings, OpenSubtitles (no login) |
| `data/Updater.kt` | In-app updater (see above) |
| `ui/*Screen.kt`, `Components.kt` | Compose TV UI. `PosterCard` shows `RankBadge` for ranked items |
| `ui/Touch.kt` | `Modifier.onTap`, needed because tv-material `Surface` ignores touch. Add it to any new clickable Surface |
| `player/PlayerActivity.kt`, `PlayerOverlay.kt` | ExoPlayer setup, remote keys, touch gestures, seek preview, resume |
| `player/SamExtractors.kt` | Swaps Media3's MKV extractor for ours |
| `androidx/media3/extractor/mkv/SamMatroskaExtractor.java` | **Patched copy of Media3 1.9.0 MatroskaExtractor.** Follows SeekHead chains (up to 4 hops) and fetches Tracks/Cues placed at the end of re-muxed "HDHub" WEB files. Without this those files are unseekable (forward jumps to start) or play a black screen. If you upgrade Media3, re-apply the patch to the new upstream file |

## The owner's TV (test device)

Haier MatrixTV (Android 14, MediaTek, 4 × 1.68 GHz, **32-bit only (armeabi-v7a)**, 1.8 GB RAM with about 700 MB free,
heap limit 192 MB). UI is 1920×1080 at density 320 = **960×540 dp**. Hardware HEVC/AVC/AV1/VP9/Dolby Vision decoders.
Audio is the built-in speakers only.

Wireless adb (pairing already done; the **port changes**, so ask the owner, or find it with
`dns-sd -B _adb-tls-connect._tcp`):
```bash
A(){ .tools/sdk/platform-tools/adb -s 192.168.0.101:<port> "$@"; }   # use a function; a variable won't split in zsh
A connect 192.168.0.101:<port>
A shell dumpsys package com.sam.cinema | grep versionName
A logcat -d -s SamPlayer      # player logs: state=… pos=… dur=…
```
As of 2026-12-15 the TV runs the real 1.5 (installed through the in-app updater) and no `adb reverse` is set.

## Status / next ideas

- 1.5 released 2026-12-15 (tag `v1.5`). A stray tag `v15` exists on GitHub. It's harmless and can be deleted.
- Not yet verified on a real device: player touch gestures on a phone, and memory use during long playback on the TV.
- README.md is partly stale (libVLC, paths `~/Experiment/Sam`, `SamCinema.apk`). `install.sh` uses port 5555,
  which doesn't match the TV's TLS wireless debugging.
