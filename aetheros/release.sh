#!/usr/bin/env bash
# Publish an aetherOS build: GitHub release with the zip, then the build goes into
# aetheros/ota/r8q.json, the feed the phone's Updater reads.
#
#   aetheros/release.sh out/aetheros/aetherOS-27-RioDeJaneiro-<id>-r8q.zip
#
# Runs on macOS or Linux. Needs gh, logged in (gh auth login) with push access to
# the repository, python3 and curl. The release is marked as a pre-release
# until a build has been booted on a phone.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
REPO=vHydraLabs/aetherKernel
BRANCH=ccr-91b90d30-rh3imx
FEED=$ROOT/aetheros/ota/r8q.json
die() { echo "release: $*" >&2; exit 1; }

Z=$(cd "$(dirname "$1")" && pwd)/$(basename "$1"); NAME=$(basename "$Z"); J=${Z%.zip}.json
[ -f "$Z" ] && [ -f "$J" ] || die "need $Z and its .json from build.sh"
read -r sha size url < <(python3 -I -c 'import json,sys; f=json.load(open(sys.argv[1]))["files"][0]; print(f["sha256"], f["size"], f["url"])' "$J")
read -r fsha fsize < <(python3 -I -c '
import hashlib, os, sys
h = hashlib.sha256()
with open(sys.argv[1], "rb") as f:
    while c := f.read(1 << 20): h.update(c)
print(h.hexdigest(), os.path.getsize(sys.argv[1]))' "$Z")
[ "$fsha" = "$sha" ] || die "$NAME does not match its .json (SHA-256)"
[ "$fsize" = "$size" ] || die "size mismatch"
TAG=$(echo "$url" | sed -n 's#.*/releases/download/\([^/]*\)/.*#\1#p')
[ -n "$TAG" ] || die "no tag in $url"
BUILD_ID=${TAG#aetheros-27-}

# "based on LineageOS 24.0 (20261226)" from the installer banner
base=$(unzip -p "$Z" META-INF/com/google/android/updater-script | sed -n 's/.*based on LineageOS [^ ]* (\([0-9]*\)).*/\1/p')
[ -n "$base" ] || die "no LineageOS date in the installer banner"
notes=$(mktemp)
cat > "$notes" <<NOTES
aetherOS 27 Río de Janeiro for the Galaxy S20 FE (SM-G780G, r8q): the official LineageOS 24.0 build of $base, rebranded, with LineageOS' own kernel. Built with \`aetheros/build.sh\`; see docs/AETHEROS.md.

**Not yet booted on a phone.** Keep the official LineageOS zip of the same date at hand to go back.

- Install from TWRP or Lineage Recovery. Coming from One UI or UN1CA: Format Data first.
- Later aetherOS builds show up in Settings > System > aetherOS updates.
- SHA-256: \`$sha\`

The zip carries LineageOS' vendor image, which includes Samsung's proprietary firmware files, as every LineageOS build for this phone does.
NOTES

echo "== release $TAG"
id=$(gh api "repos/$REPO/releases/tags/$TAG" --jq .id 2>/dev/null) || id=
if ! [[ $id =~ ^[0-9]+$ ]]; then
  id=$(gh api -X POST "repos/$REPO/releases" -f tag_name="$TAG" -f target_commitish="$BRANCH" \
    -f name="aetherOS 27 Río de Janeiro ($BUILD_ID)" -F prerelease=true -F body=@"$notes" --jq .id)
fi
rm -f "$notes"
echo "release id $id"
if ! gh api "repos/$REPO/releases/$id/assets" --jq '.[].name' | grep -qx "$NAME"; then
  echo "== uploading $NAME ($size bytes)"
  gh api -X POST "https://uploads.github.com/repos/$REPO/releases/$id/assets?name=$NAME" \
    -H "Content-Type: application/zip" --input "$Z" --jq '.name + " " + (.size|tostring)'
fi
if ! gh api "repos/$REPO/releases/$id/assets" --jq '.[].name' | grep -qx "$NAME.sha256"; then
  echo "$sha  $NAME" > "$Z.sha256"
  gh api -X POST "https://uploads.github.com/repos/$REPO/releases/$id/assets?name=$NAME.sha256" \
    -H "Content-Type: text/plain" --input "$Z.sha256" --jq .name
fi

echo "== checking the download link"
# What the Updater does: one redirect, then the file, same size.
final=$(curl -sIL -o /dev/null -w '%{http_code} %{size_download} %{url_effective}' "$url")
len=$(curl -sIL "$url" | tr -d '\r' | awk 'tolower($1)=="content-length:" {v=$2} END {print v}')
echo "$final, length $len"
[ "${final%% *}" = 200 ] && [ "$len" = "$size" ] || die "the download link does not serve the zip"

echo "== feed"
python3 -I - "$FEED" "$J" <<'PY'
import json, sys
feed, entry = json.load(open(sys.argv[1])), json.load(open(sys.argv[2]))
name = entry["files"][0]["filename"]
# Only the newest build: older ones look the same in the Updater (same name and
# day, about the same size), and a phone on any older build gets the newest.
feed = [max([e for e in feed if e["files"][0]["filename"] != name] + [entry], key=lambda e: e["datetime"])]
json.dump(feed, open(sys.argv[1], "w"), indent=2)
open(sys.argv[1], "a").write("\n")
print("feed:", feed[0]["files"][0]["filename"])
PY
echo "Now commit and push aetheros/ota/r8q.json to $BRANCH."
