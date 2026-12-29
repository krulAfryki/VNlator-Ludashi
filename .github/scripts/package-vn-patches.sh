#!/usr/bin/env bash
# Packages the patched Wine DLLs and VNprobe (wine_patches/ and vnprobe/ under $VN_ASSETS,
# default app/src/main/assets) for the
# in-app "Update Wine patches & VN Probe" button: vn-patches.zip + vn-patches-manifest.json
# (build number, commit, SHA-256 of the zip and of every file). The manifest is also put into
# the assets dir. The manifest "run" is $VN_RUN (publish-vn-patches.sh: previous set + 1, so it keeps
# increasing across the separate patch/probe workflows), else GITHUB_RUN_NUMBER.
set -euo pipefail
assets="${VN_ASSETS:-app/src/main/assets}"
out="${1:?output dir}"
mkdir -p "$out"
rm -f "$out/vn-patches.zip"
(cd "$assets" && zip -qr -X "$out/vn-patches.zip" wine_patches vnprobe)
python3 - "$assets" "$out" <<'PY'
import hashlib, json, os, subprocess, sys, zipfile
assets, out = sys.argv[1], sys.argv[2]
zpath = os.path.join(out, "vn-patches.zip")
files = {}
with zipfile.ZipFile(zpath) as z:
    for info in z.infolist():
        if not info.is_dir():
            files[info.filename] = hashlib.sha256(z.read(info)).hexdigest()
# Commit time of the sources: the app uses it to tell which of two sets is newer.
commit_time = subprocess.run(["git", "log", "-1", "--format=%ct"], capture_output=True, text=True).stdout.strip()
manifest = {
    "time": int(commit_time or 0),
    "run": int(os.environ.get("VN_RUN") or os.environ["GITHUB_RUN_NUMBER"]),
    "sha": os.environ.get("GITHUB_SHA", ""),
    "branch": os.environ.get("GITHUB_REF_NAME", ""),
    # The commit each part was built from (publish-vn-patches.sh): the two are published separately.
    "parts": json.loads(os.environ.get("VN_PARTS") or "{}"),
    "runtime": "wine-11.9-arm64ec",
    "zip_sha256": hashlib.sha256(open(zpath, "rb").read()).hexdigest(),
    "files": files,
}
text = json.dumps(manifest, indent=1, sort_keys=True)
for path in (os.path.join(out, "vn-patches-manifest.json"), os.path.join(assets, "vn-patches-manifest.json")):
    open(path, "w").write(text)
print(f"{len(files)} files, run {manifest['run']}")
PY
