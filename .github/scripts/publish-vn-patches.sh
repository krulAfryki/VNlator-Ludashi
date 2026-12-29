#!/usr/bin/env bash
# Publishes one freshly built part (wine_patches or vnprobe, built into app/src/main/assets/<part>)
# to the rolling release vn-patches-latest used by the in-app updater: takes the other part from
# the currently published set, repackages both (package-vn-patches.sh) with run = previous run + 1
# and uploads zip, then manifest. Without PUBLISH=1 it only packages into OUT (for the artifact).
# The Wine-patch and VNprobe workflows each run this; a publish takes seconds, so two overlapping
# runs are unlikely, and the later one would at worst republish the other part's previous build.
set -euo pipefail
part="${1:?wine_patches|vnprobe}"
out="${2:?output dir}"
case "$part" in wine_patches|vnprobe) ;; *) echo "bad part $part" >&2; exit 2 ;; esac
src="app/src/main/assets/$part"
[ -d "$src" ] || { echo "$src not built" >&2; exit 1; }
merged="${RUNNER_TEMP:-/tmp}/vn-merged"
rm -rf "$merged"; mkdir -p "$merged" "$out"
prev=0 parts='{}'
if bash .github/scripts/fetch-vn-patches.sh "$merged"; then
  prev=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["run"])' "$merged/vn-patches-manifest.json")
  parts=$(python3 -c 'import json,sys; m=json.load(open(sys.argv[1])); print(json.dumps(m.get("parts") or dict.fromkeys(("wine_patches","vnprobe"), m["sha"])))' "$merged/vn-patches-manifest.json")
else
  echo "no usable published set: publishing only $part"
  rm -rf "$merged"; mkdir -p "$merged"
fi
rm -rf "${merged:?}/$part"; cp -a "$src" "$merged/$part"
other=vnprobe; [ "$part" = vnprobe ] && other=wine_patches
[ -d "$merged/$other" ] || mkdir -p "$merged/$other"
VN_PARTS=$(python3 -c 'import json,sys; p=json.loads(sys.argv[1]); p[sys.argv[2]]=sys.argv[3]; print(json.dumps(p))' "$parts" "$part" "${GITHUB_SHA:-}")
export VN_PARTS VN_ASSETS="$merged" VN_RUN=$((prev + 1))
bash .github/scripts/package-vn-patches.sh "$out"
if [ "${PUBLISH:-0}" = 1 ]; then
  if ! gh release view vn-patches-latest >/dev/null 2>&1; then
    gh release create vn-patches-latest --prerelease --target "$GITHUB_SHA" \
      --title "Wine patches + VN Probe (latest CI build)" \
      --notes "Rolling release used by the app's Settings → Update Wine patches & VN Probe. Updated by the Wine patches and VNprobe workflows of the VN branch; the debug APK bundles the set published here."
  fi
  # zip first: a manifest never points at a zip that is not uploaded yet
  gh release upload vn-patches-latest "$out/vn-patches.zip" --clobber
  gh release upload vn-patches-latest "$out/vn-patches-manifest.json" --clobber
  echo "published set run $VN_RUN"
fi
