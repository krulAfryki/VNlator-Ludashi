#!/usr/bin/env bash
# APK workflow: puts the Wine patch + VNprobe set for THIS commit into app/src/main/assets.
# Starts from the set published on vn-patches-latest and rebuilds a part (Wine DLLs or VNprobe with its
# helpers) only when its sources differ from the commit that set was published from, so an APK never
# ships older patches than its own source tree. Nothing is published from here.
set -euo pipefail
assets=app/src/main/assets
tmp="${RUNNER_TEMP:-/tmp}/vn-bundle"
rm -rf "$tmp"; mkdir -p "$tmp"

published=""; run=0
if bash .github/scripts/fetch-vn-patches.sh "$assets"; then
  read -r run published < <(python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); print(m["run"], m.get("sha",""))' "$assets/vn-patches-manifest.json")
  # The checkout is shallow: the published commit is fetched on its own.
  git cat-file -e "$published^{commit}" 2>/dev/null || git fetch -q --depth 1 origin "$published" || published=""
fi

changed() { [ -z "$published" ] || ! git diff --quiet "$published" HEAD -- "$@"; }
install_tools() {
  for attempt in 1 2 3; do
    timeout 120 sudo apt-get update -q -o Acquire::Retries=3 -o Acquire::http::Timeout=20 &&
    timeout 300 sudo apt-get install -y -q --no-install-recommends -o Acquire::Retries=3 -o Acquire::http::Timeout=20 "$@" && return 0
    echo "apt attempt $attempt failed, retrying"; sleep 10
  done
  return 1
}

rebuilt=0
if changed wine-patches .github/scripts/build-wine-patches.sh .github/scripts/build-wine-patches-arm64ec.sh \
    .github/scripts/check-arm64ec-dlls.py .github/scripts/wine-arm64ec-reference.json; then
  echo "Wine patches differ from the published set ($published): building them"
  install_tools gcc-mingw-w64-i686 g++-mingw-w64-i686 flex bison
  rm -rf "$assets/wine_patches"
  bash .github/scripts/build-wine-patches.sh
  bash .github/scripts/build-wine-patches-arm64ec.sh
  rebuilt=1
fi
if changed tools/vnprobe; then
  echo "VNprobe differs from the published set ($published): building it"
  pkgs=(gcc-mingw-w64-i686 g++-mingw-w64-i686 g++-mingw-w64-x86-64)
  # The published clips are still right unless their script changed.
  if changed tools/vnprobe/media.sh; then rm -rf "$assets/vnprobe"; fi
  [ -f "$assets/vnprobe/media/.complete" ] || pkgs+=(ffmpeg)
  install_tools "${pkgs[@]}"
  bash tools/vnprobe/build.sh "$assets/vnprobe"
  rebuilt=1
fi
if [ "$rebuilt" = 1 ]; then
  # Same number the next publish gets, so the app prefers this set over the published one.
  VN_RUN=$((run + 1)) bash .github/scripts/package-vn-patches.sh "$tmp"
fi
