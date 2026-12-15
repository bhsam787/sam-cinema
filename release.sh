#!/bin/bash
# Publishes the current version as a GitHub Release. Every Sam Cinema (1.5 or newer) checks for it
# when it starts and offers "Update now" -> Android's Install screen.
#
#   1. Bump versionCode + versionName in app/build.gradle.kts
#   2. Write what's new in release-notes.md (shown on the TV)
#   3. ./release.sh
#
# One-time setup: save a GitHub token in the Mac's Keychain (see README.md, "Releasing updates").
set -euo pipefail
cd "$(dirname "$0")"
REPO="bhsam787/sam-cinema"

TOKEN="${GITHUB_TOKEN:-$(security find-generic-password -a sam-cinema -s github-token -w 2>/dev/null || true)}"
if [ -z "$TOKEN" ]; then
  echo "❌ No GitHub token. Save one once with:"
  echo "   security add-generic-password -a sam-cinema -s github-token -w"
  echo "   (it asks for the token; see README.md, \"Releasing updates\")"
  exit 1
fi
[ -s release-notes.md ] || { echo "❌ Write what's new in release-notes.md first."; exit 1; }

V=$(grep -oE 'versionName = "[^"]+"' app/build.gradle.kts | cut -d'"' -f2)
CODE=$(grep -oE 'versionCode = [0-9]+' app/build.gradle.kts | grep -oE '[0-9]+')

# Never publish something the TVs would not see as newer.
LIVE=$(curl -sfL "https://github.com/$REPO/releases/latest/download/update.json" \
  | python3 -I -c 'import sys,json; print(json.load(sys.stdin)["versionCode"])' 2>/dev/null || echo 0)
if [ "$CODE" -le "$LIVE" ]; then
  echo "❌ versionCode $CODE is not newer than the live release ($LIVE)."
  echo "   Raise versionCode and versionName in app/build.gradle.kts."
  exit 1
fi

# Tag the exact commit if it is on GitHub; otherwise the tag goes on GitHub's main branch.
TARGET=main
if git fetch -q origin 2>/dev/null && [ -n "$(git branch -r --contains HEAD 2>/dev/null)" ]; then
  TARGET=$(git rev-parse HEAD)
else
  echo "⚠️  Your latest commit isn't pushed to GitHub; the release tag will point at GitHub's main."
fi
[ -z "$(git status --porcelain -- app)" ] || echo "⚠️  The app has uncommitted changes; they are included in this build."

./build.sh
APK="SamCinema-$V.apk"
SHA=$(shasum -a 256 "$APK" | cut -d' ' -f1)
SIZE=$(stat -f%z "$APK")

WORK=$(mktemp -d); trap 'rm -rf "$WORK"' EXIT
python3 -I - "$V" "$CODE" "$SHA" "$SIZE" "$REPO" "$TARGET" "$WORK" <<'PY'
import json, sys
v, code, sha, size, repo, target, work = sys.argv[1:]
notes = open("release-notes.md", encoding="utf-8").read().strip()
apk = f"SamCinema-{v}.apk"
json.dump({"versionCode": int(code), "versionName": v, "notes": notes,
           "apk": f"https://github.com/{repo}/releases/download/v{v}/{apk}",
           "size": int(size), "sha256": sha},
          open(f"{work}/update.json", "w"), ensure_ascii=False, indent=1)
json.dump({"tag_name": f"v{v}", "target_commitish": target, "name": f"Sam Cinema {v}",
           "body": notes, "make_latest": "true"},
          open(f"{work}/release.json", "w"), ensure_ascii=False)
PY

# The token goes to curl on stdin, not on the command line.
api() { printf 'header = "Authorization: Bearer %s"\n' "$TOKEN" | curl -sS -K - -H "Accept: application/vnd.github+json" "$@"; }

echo "Publishing v$V to GitHub…"
RESP=$(api -X POST "https://api.github.com/repos/$REPO/releases" --data-binary "@$WORK/release.json")
ID=$(printf '%s' "$RESP" | python3 -I -c 'import sys,json; print(json.load(sys.stdin).get("id",""))')
if [ -z "$ID" ]; then echo "❌ GitHub refused the release:"; echo "$RESP"; exit 1; fi

upload() { # file, name, content type
  api -f -o /dev/null -X POST -H "Content-Type: $3" --data-binary "@$1" \
    "https://uploads.github.com/repos/$REPO/releases/$ID/assets?name=$2"
}
upload "$APK" "$APK" "application/vnd.android.package-archive"
upload "$WORK/update.json" "update.json" "application/json" # last: TVs only see a complete release

echo "✅ Released Sam Cinema $V: https://github.com/$REPO/releases/tag/v$V"
echo "   TVs with Sam Cinema 1.5+ will offer it the next time the app opens."
