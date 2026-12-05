#!/usr/bin/env bash
# Puts the latest published Wine patches + VNprobe (release vn-patches-latest, built by vn-patches.yml)
# into the APK assets. Verifies the zip against the manifest. Missing release = APK without a bundled
# set (the app then offers Settings -> Update Wine patches & VN Probe).
set -uo pipefail
assets="app/src/main/assets"
tmp="${RUNNER_TEMP:-/tmp}/vn-patches-dl"
rm -rf "$tmp" && mkdir -p "$tmp"
if ! gh release download vn-patches-latest --repo "$GITHUB_REPOSITORY" --dir "$tmp" \
      --pattern vn-patches.zip --pattern vn-patches-manifest.json 2>/dev/null; then
  echo "::warning::No vn-patches-latest release yet; APK has no bundled Wine patches. Run 'Build Wine patches + VNprobe' first."
  exit 0
fi
want=$(python3 -c "import json,sys;print(json.load(open(sys.argv[1]))['zip_sha256'])" "$tmp/vn-patches-manifest.json")
have=$(sha256sum "$tmp/vn-patches.zip" | cut -d' ' -f1)
[ "$want" = "$have" ] || { echo "::error::vn-patches.zip checksum mismatch"; exit 1; }
unzip -q -o "$tmp/vn-patches.zip" -d "$assets"
cp "$tmp/vn-patches-manifest.json" "$assets/vn-patches-manifest.json"
echo "Bundled patch set run $(python3 -c "import json,sys;print(json.load(open(sys.argv[1]))['run'])" "$tmp/vn-patches-manifest.json")"
