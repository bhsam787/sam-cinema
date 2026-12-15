#!/bin/bash
# One-command release. Every Sam Cinema (1.5 or newer) sees it and offers "Update now".
#
#   ./release.sh           next version (1.5 -> 1.6); shows the notes, asks once, then does the rest
#   ./release.sh 2.0       same, but you choose the version name
#   ./release.sh --yes     no questions (for Claude / scripts: write release-notes.md first)
#
# What it does: raises versionCode/versionName, drafts release-notes.md from your commit messages
# (unless you already wrote new notes), commits + pushes, builds, publishes the GitHub Release, and
# checks that friends' apps can download it.
# One-time setup: a GitHub token in the Mac's Keychain (README.md, "Releasing updates").
set -euo pipefail
cd "$(dirname "$0")"
REPO="bhsam787/sam-cinema"
GRADLE=app/build.gradle.kts
NOTES=release-notes.md
INFO="https://github.com/$REPO/releases/latest/download/update.json"

YES=0; WANT=""
for a in "$@"; do
  case "$a" in
    -y|--yes) YES=1 ;;
    -h|--help) sed -n '2,11p' "$0"; exit 0 ;;
    -*) echo "❌ Unknown option $a (try --help)"; exit 1 ;;
    *) WANT="$a" ;;
  esac
done
ask() { [ "$YES" = 1 ] && return 0; printf '%s [Y/n] ' "$1"; read -r r; case "$r" in n|N|no|No) return 1 ;; esac; }

TOKEN="${GITHUB_TOKEN:-$(security find-generic-password -a sam-cinema -s github-token -w 2>/dev/null || true)}"
if [ -z "$TOKEN" ]; then
  echo "❌ No GitHub token. Save one once with:"
  echo "   security add-generic-password -a sam-cinema -s github-token -w"
  echo "   (it asks for the token; see README.md, \"Releasing updates\")"
  exit 1
fi

WORK=$(mktemp -d); trap 'rm -rf "$WORK"' EXIT

# ---- What is live now -------------------------------------------------------------------------
curl -sfL "$INFO" -o "$WORK/live.json" || echo '{}' > "$WORK/live.json"
read -r LIVE LIVE_NAME < <(python3 -I -c '
import json,sys; d=json.load(open(sys.argv[1])); print(d.get("versionCode",0), d.get("versionName","-"))' "$WORK/live.json")
python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1])).get("notes","").strip())' "$WORK/live.json" > "$WORK/live-notes.txt"

# ---- Next version -----------------------------------------------------------------------------
CODE=$(grep -oE 'versionCode = [0-9]+' "$GRADLE" | grep -oE '[0-9]+')
V=$(grep -oE 'versionName = "[^"]+"' "$GRADLE" | cut -d'"' -f2)
if [ "$CODE" -le "$LIVE" ]; then
  CODE=$((LIVE + 1))
  [ "$V" = "$LIVE_NAME" ] && V=$(python3 -I -c 'import sys; p=sys.argv[1].split("."); p[-1]=str(int(p[-1])+1); print(".".join(p))' "$V")
fi
[ -n "$WANT" ] && V="$WANT"
[ "$V" != "$LIVE_NAME" ] || { echo "❌ Version name $V is already released. Run: ./release.sh <new name>"; exit 1; }
git fetch -q --tags origin 2>/dev/null || true
if git ls-remote --exit-code --tags origin "refs/tags/v$V" >/dev/null 2>&1; then
  echo "❌ Tag v$V already exists on GitHub. Choose another name: ./release.sh <name>"; exit 1
fi

# ---- Notes (shown to friends on the TV) -------------------------------------------------------
current_notes() { [ -f "$NOTES" ] && sed -e 's/[[:space:]]*$//' "$NOTES" | sed -e '/./,$!d' || true; }
if [ ! -s "$NOTES" ] || [ "$(current_notes)" = "$(cat "$WORK/live-notes.txt")" ]; then
  SINCE=""; git rev-parse -q --verify "refs/tags/v$LIVE_NAME" >/dev/null && SINCE="v$LIVE_NAME..HEAD"
  git log --no-merges --format='- %s' $SINCE -- app 2>/dev/null | head -15 > "$NOTES" || true
  DRAFTED=1
  [ -s "$NOTES" ] || { echo "- Small fixes and improvements." > "$NOTES"; DRAFTED=2; }
else
  DRAFTED=0
fi

echo
echo "Sam Cinema $V  (versionCode $CODE; live now: $LIVE_NAME / $LIVE)"
echo "What's new (friends see this on the TV):"
sed 's/^/   /' "$NOTES"
echo
if [ "$YES" != 1 ]; then
  [ "$DRAFTED" = 1 ] && echo "These notes were drafted from your commit messages. Press e to make them friendlier."
  [ "$DRAFTED" = 2 ] && echo "No app commits since $LIVE_NAME, so these are placeholder notes. Press e to write your own."
  printf 'Press Enter to release, e to edit the notes first, n to cancel: '
  read -r r
  case "$r" in
    n|N) echo "Cancelled. Nothing was changed except $NOTES."; exit 0 ;;
    e|E) "${EDITOR:-nano}" "$NOTES"; echo; sed 's/^/   /' "$NOTES"; echo; ask "Release with these notes?" || exit 0 ;;
  esac
fi

# ---- Commit + push ----------------------------------------------------------------------------
OTHER=$(git status --porcelain -- app | grep -v " $GRADLE\$" || true)
if [ -n "$OTHER" ]; then
  echo "⚠️  These app changes aren't committed, so they would be in the APK but not on GitHub:"
  echo "$OTHER" | sed 's/^/   /'
  if [ "$YES" = 1 ]; then echo "❌ Commit them first."; exit 1; fi
  ask "Continue anyway?" || exit 1
fi
sed -i '' -E "s/versionCode = [0-9]+/versionCode = $CODE/; s/versionName = \"[^\"]+\"/versionName = \"$V\"/" "$GRADLE"
git add "$GRADLE" "$NOTES"
git diff --cached --quiet -- "$GRADLE" "$NOTES" || git commit -q -m "Release $V" -- "$GRADLE" "$NOTES"
BRANCH=$(git rev-parse --abbrev-ref HEAD)
[ "$BRANCH" = main ] || echo "⚠️  You are on branch $BRANCH, not main."
echo "Pushing to GitHub…"
git push -q origin "$BRANCH" || { echo "❌ Push failed (pull first?). Nothing was published."; exit 1; }
TARGET=$(git rev-parse HEAD)

# ---- Build ------------------------------------------------------------------------------------
./build.sh
APK="SamCinema-$V.apk"
SHA=$(shasum -a 256 "$APK" | cut -d' ' -f1)
SIZE=$(stat -f%z "$APK")

python3 -I - "$V" "$CODE" "$SHA" "$SIZE" "$REPO" "$TARGET" "$WORK" "$NOTES" <<'PY'
import json, sys
v, code, sha, size, repo, target, work, notes_file = sys.argv[1:]
notes = open(notes_file, encoding="utf-8").read().strip()
apk = f"SamCinema-{v}.apk"
json.dump({"versionCode": int(code), "versionName": v, "notes": notes,
           "apk": f"https://github.com/{repo}/releases/download/v{v}/{apk}",
           "size": int(size), "sha256": sha},
          open(f"{work}/update.json", "w"), ensure_ascii=False, indent=1)
json.dump({"tag_name": f"v{v}", "target_commitish": target, "name": f"Sam Cinema {v}",
           "body": notes, "make_latest": "true"},
          open(f"{work}/release.json", "w"), ensure_ascii=False)
PY

# ---- Publish ----------------------------------------------------------------------------------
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

# ---- Check it the way friends' apps do --------------------------------------------------------
echo "Checking the download (GitHub can take a few minutes to refresh)…"
ok=0
for _ in $(seq 1 20); do
  if curl -sfL "$INFO" -o "$WORK/check.json" \
     && [ "$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["versionCode"])' "$WORK/check.json")" = "$CODE" ] \
     && curl -sfL "https://github.com/$REPO/releases/download/v$V/$APK" -o "$WORK/check.apk" \
     && [ "$(shasum -a 256 "$WORK/check.apk" | cut -d' ' -f1)" = "$SHA" ]; then ok=1; break; fi
  sleep 15
done

echo
echo "✅ Released Sam Cinema $V: https://github.com/$REPO/releases/tag/v$V"
if [ "$ok" = 1 ]; then
  echo "   Checked: friends' apps can see and download it. They get \"Update now\" next time the app opens."
else
  echo "⚠️  Published, but GitHub isn't serving it yet. Try again in a few minutes:"
  echo "   curl -sL $INFO"
fi
