#!/usr/bin/env bash
# Downloads the current Wine patch + VNprobe set from the rolling release vn-patches-latest and
# unpacks it into DEST (wine_patches/, vnprobe/, vn-patches-manifest.json) after checking the zip
# and every file against the manifest. Exit 1 when the release has no (valid) set yet.
# Used by the APK workflow (bundles the set) and publish-vn-patches.sh (replaces one part).
set -euo pipefail
dest="${1:?destination dir}"
repo="${GITHUB_REPOSITORY:?}"
base="https://github.com/$repo/releases/download/vn-patches-latest"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
get() { curl -fsSL --retry 4 --retry-delay 5 --connect-timeout 30 -o "$2" "$base/$1"; }
get vn-patches-manifest.json "$tmp/manifest.json" || { echo "no published manifest"; exit 1; }
get vn-patches.zip "$tmp/vn-patches.zip" || { echo "no published zip"; exit 1; }
mkdir -p "$tmp/out"
python3 -I - "$tmp/manifest.json" "$tmp/vn-patches.zip" "$tmp/out" <<'PY'
import hashlib, json, os, sys, zipfile
manifest_path, zpath, dest = sys.argv[1:]
m = json.load(open(manifest_path))
if hashlib.sha256(open(zpath, 'rb').read()).hexdigest() != m['zip_sha256']:
    sys.exit('zip does not match the manifest (upload in progress?)')
with zipfile.ZipFile(zpath) as z:
    for info in z.infolist():
        if info.is_dir():
            continue
        name = info.filename
        if '..' in name or name.startswith('/') or not name.startswith(('wine_patches/', 'vnprobe/')):
            sys.exit('unexpected entry ' + name)
        data = z.read(info)
        if hashlib.sha256(data).hexdigest() != m['files'].get(name):
            sys.exit('hash mismatch ' + name)
        out = os.path.join(dest, name)
        os.makedirs(os.path.dirname(out), exist_ok=True)
        open(out, 'wb').write(data)
open(os.path.join(dest, 'vn-patches-manifest.json'), 'w').write(open(manifest_path).read())
print('set run', m['run'], 'from', m.get('sha', '')[:10], len(m['files']), 'files')
PY
# only a fully verified set reaches DEST
mkdir -p "$dest"
rm -rf "${dest:?}/wine_patches" "${dest:?}/vnprobe"
cp -a "$tmp/out/." "$dest/"
