#!/usr/bin/env bash
# APK workflow: puts the Wine patch + VNprobe set for THIS commit into app/src/main/assets.
# Starts from the set published on vn-patches-latest and rebuilds a part (Wine DLLs or VNprobe with its
# helpers) only when its sources differ from the commit that set was published from, so an APK never
# ships older patches than its own source tree. Nothing is published from here.
set -euo pipefail
assets=app/src/main/assets
tmp="${RUNNER_TEMP:-/tmp}/vn-bundle"
rm -rf "$tmp"; mkdir -p "$tmp"

wine=""; probe=""; run=0
if bash .github/scripts/fetch-vn-patches.sh "$assets"; then
  read -r run wine probe < <(python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); p=m.get("parts") or {}; print(m["run"], *(p.get(k) or m["sha"] for k in ("wine_patches","vnprobe")))' "$assets/vn-patches-manifest.json")
  # The checkout is shallow: the published commits are fetched on their own.
  have() { git cat-file -e "$1^{commit}" 2>/dev/null || git fetch -q --depth 1 origin "$1"; }
  have "$wine" || wine=""
  have "$probe" || probe=""
fi

# changed COMMIT PATH...: whether the sources differ from those the published part was built from.
changed() { local published="$1"; shift; [ -z "$published" ] || ! git diff --quiet "$published" HEAD -- "$@"; }
install_tools() {
  for attempt in 1 2 3; do
    timeout 120 sudo apt-get update -q -o Acquire::Retries=3 -o Acquire::http::Timeout=20 &&
    timeout 300 sudo apt-get install -y -q --no-install-recommends -o Acquire::Retries=3 -o Acquire::http::Timeout=20 "$@" && return 0
    echo "apt attempt $attempt failed, retrying"; sleep 10
  done
  return 1
}

rebuilt=0
if changed "$wine" wine-patches .github/scripts/build-wine-patches.sh .github/scripts/build-wine-patches-arm64ec.sh \
    .github/scripts/check-arm64ec-dlls.py .github/scripts/wine-arm64ec-reference.json; then
  echo "Wine patches differ from the published set ($wine): building them"
  install_tools gcc-mingw-w64-i686 g++-mingw-w64-i686 flex bison
  rm -rf "$assets/wine_patches"
  bash .github/scripts/build-wine-patches.sh
  bash .github/scripts/build-wine-patches-arm64ec.sh
  rebuilt=1
fi
if changed "$probe" tools/vnprobe; then
  echo "VNprobe differs from the published set ($probe): building it"
  pkgs=(gcc-mingw-w64-i686 g++-mingw-w64-i686 g++-mingw-w64-x86-64)
  # The published clips are still right unless their script changed.
  if changed "$probe" tools/vnprobe/media.sh; then rm -rf "$assets/vnprobe"; fi
  [ -f "$assets/vnprobe/media/.complete" ] || pkgs+=(ffmpeg)
  install_tools "${pkgs[@]}"
  bash tools/vnprobe/build.sh "$assets/vnprobe"
  rebuilt=1
fi
if [ "$rebuilt" = 1 ]; then
  # Same number the next publish gets, so the app prefers this set over the published one.
  VN_RUN=$((run + 1)) bash .github/scripts/package-vn-patches.sh "$tmp"
fi
