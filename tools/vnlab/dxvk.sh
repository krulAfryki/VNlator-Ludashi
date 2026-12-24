#!/usr/bin/env bash
# Runs a lab command with the phone's DXVK instead of wined3d, on Mesa's software Vulkan driver (lavapipe).
#   dxvk.sh PREFIX command...      e.g. dxvk.sh dx tools/vnlab/vnprobe.sh --prefix dx -- mf.session
# PREFIX is an existing lab prefix; its D3D DLLs are replaced (keep a separate prefix for DXVK runs).
# DXVK_VERSION=2.3.1 picks app/src/main/assets/dxwrapper/dxvk-<version>.tzst.
# Drawing is slow (a CPU does it): judge pictures, colours and errors, not speed.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
lab="${VNLAB:-/opt/vnlab}"
prefix="$lab/var/prefixes/$1/drive_c/windows"; shift
[ -d "$prefix/syswow64" ] || { echo "no lab prefix with syswow64: $prefix"; exit 1; }
driver="$lab/lvp"
if [ ! -f "$driver/lvp64.json" ]; then
    mkdir -p "$driver"
    # Unpacked, not installed: the 32-bit driver package of the lab host stays as it is.
    (cd "$driver" && apt-get download mesa-vulkan-drivers:amd64 && dpkg -x mesa-vulkan-drivers*_amd64.deb . && rm -f ./*.deb)
    lib="$(find "$driver" -name libvulkan_lvp.so | head -1)"
    printf '{"file_format_version":"1.0.0","ICD":{"library_path":"%s","api_version":"1.3.0"}}' "$lib" > "$driver/lvp64.json"
fi
unpacked="$(mktemp -d)"
trap 'rm -rf "$unpacked"' EXIT
zstd -dc "$root/app/src/main/assets/dxwrapper/dxvk-${DXVK_VERSION:-2.3.1}.tzst" | tar x -C "$unpacked"
# As the app does: DXVK before 2.4 without a d3d8 of its own gets d8vk on top.
if [ ! -f "$unpacked/syswow64/d3d8.dll" ]; then
    zstd -dc "$root/app/src/main/assets/dxwrapper/d8vk-1.0.tzst" | tar x -C "$unpacked"
fi
for dir in system32 syswow64; do cp --remove-destination "$unpacked/$dir"/*.dll "$prefix/$dir/"; done
export VK_ICD_FILENAMES="$driver/lvp64.json" VK_DRIVER_FILES="$driver/lvp64.json"
export WINEDLLOVERRIDES="${WINEDLLOVERRIDES:+$WINEDLLOVERRIDES;}d3d8,d3d9,d3d11,dxgi,d3d10core=n,b"
export DXVK_LOG_LEVEL="${DXVK_LOG_LEVEL:-warn}"
"$@"
