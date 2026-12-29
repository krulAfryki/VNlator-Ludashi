#!/usr/bin/env bash
# The patched WoWBox64 (build-wowbox64.sh) as the app's updater (VnWowBox64.java) and the APK take it: the archive
# plus a manifest (build number, commit and its time, SHA-256 of the archive, hash of the sources).
#
#   wowbox64-vn.sh build DIR    builds DIR/wowbox64-vn.tzst + wowbox64-vn-manifest.json; with PUBLISH=1 uploads both
#                               to the release vn-patches-latest (workflow wowbox64.yml)
#   wowbox64-vn.sh bundle DIR   APK job: DIR/wowbox64-<version>.tzst + manifest, from the release when it was
#                               built from the same sources, else built here
set -euo pipefail
mode="${1:?build|bundle}" dir="${2:?directory}"
version=0.4.5-vn   # DefaultVersion.WOWBOX64_VN
repo="${GITHUB_REPOSITORY:-krulAfryki/VNlator-Ludashi}"
base="https://github.com/$repo/releases/download/vn-patches-latest"
manifest=wowbox64-vn-manifest.json archive=wowbox64-vn.tzst
mkdir -p "$dir"
tmp="$(mktemp -d)"; trap 'rm -rf -- "$tmp"' EXIT
sources=$(cat .github/scripts/build-wowbox64.sh wowbox64-patches/*.patch | sha256sum | cut -d' ' -f1)
field() { python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get(sys.argv[2],""))' "$1" "$2"; }
get() { curl -fsSL --retry 4 --retry-delay 5 --connect-timeout 30 -o "$tmp/old-$1" "$base/$1"; }

prev=0
if get "$manifest"; then prev=$(field "$tmp/old-$manifest" run); else echo "no published WoWBox64"; fi

if [ "$mode" = bundle ] && [ "$prev" != 0 ] && [ "$(field "$tmp/old-$manifest" source)" = "$sources" ] && get "$archive" &&
   [ "$(sha256sum "$tmp/old-$archive" | cut -d' ' -f1)" = "$(field "$tmp/old-$manifest" sha256)" ]; then
  echo "using the published build $prev"
  mv "$tmp/old-$archive" "$tmp/$archive"; mv "$tmp/old-$manifest" "$tmp/$manifest"
else
  bash .github/scripts/build-wowbox64.sh "$tmp/$archive"
  RUN=$((prev + 1)) python3 - "$tmp" "$version" "$sources" <<'PY'
import hashlib, json, os, subprocess, sys
tmp, version, sources = sys.argv[1:]
time = subprocess.run(["git", "log", "-1", "--format=%ct"], capture_output=True, text=True, check=True).stdout.strip()
sha = subprocess.run(["git", "rev-parse", "HEAD"], capture_output=True, text=True, check=True).stdout.strip()
data = open(os.path.join(tmp, "wowbox64-vn.tzst"), "rb").read()
json.dump({"version": version, "run": int(os.environ["RUN"]), "time": int(time), "sha": sha, "source": sources,
           "sha256": hashlib.sha256(data).hexdigest()}, open(os.path.join(tmp, "wowbox64-vn-manifest.json"), "w"), indent=1)
PY
fi

if [ "$mode" = bundle ]; then mv "$tmp/$archive" "$dir/wowbox64-$version.tzst"; else mv "$tmp/$archive" "$dir/"; fi
mv "$tmp/$manifest" "$dir/"
cat "$dir/$manifest"; echo
if [ "$mode" = build ] && [ "${PUBLISH:-0}" = 1 ]; then
  # archive first: a manifest never points at an archive that is not uploaded yet
  gh release upload vn-patches-latest "$dir/$archive" --clobber
  gh release upload vn-patches-latest "$dir/$manifest" --clobber
  echo "published WoWBox64 build $((prev + 1))"
fi
