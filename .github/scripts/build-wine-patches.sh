#!/usr/bin/env bash
# Builds patched Wine builtin PE DLLs from upstream source + wine-patches/ and stages them
# as app assets. The app overlays them onto the matching bundled runtime at launch
# (see WinePatchOverlay.java). Only i386 for now: visual novels are almost all 32-bit.
set -euo pipefail

WINE_TAG="wine-11.9"
RUNTIME_ID="wine-11.9-arm64ec"
MODULES=(quartz qasf winegstreamer evr wmp winmm gdi32 mfreadwrite mciqtz32 msvfw32 msrle32 ddraw amstream mf mfplat dmime dmusic dmband dmloader dswave msvidc32 mciavi32 mcicda user32 gdiplus wined3d powershell.exe cmd.exe wshom.ocx)

repo_root="$(cd "$(dirname "$0")/../.." && pwd)"
work="${RUNNER_TEMP:-/tmp}/wine-patches-build"
out="$repo_root/app/src/main/assets/wine_patches/$RUNTIME_ID/lib/wine/i386-windows"

rm -rf "$work" && mkdir -p "$work"
for attempt in 1 2 3; do
    rm -rf "$work/wine"
    timeout 600 git clone -q --depth 1 --branch "$WINE_TAG" https://github.com/wine-mirror/wine "$work/wine" && break
    [ "$attempt" = 3 ] && { echo "::error::wine clone failed"; exit 1; }
    echo "wine clone attempt $attempt failed, retrying"; sleep 15
done

for patch in "$repo_root"/wine-patches/*/*.patch; do
    echo "Applying $(basename "$patch")"
    git -C "$work/wine" apply --verbose "$patch"
done

mkdir -p "$work/build"
cd "$work/build"
# --enable-winegstreamer: only its PE DLL is built (no GStreamer headers needed); the unix
# side (winegstreamer.so) stays the runtime's own, whose call table matches vanilla 11.9.
"$work/wine/configure" --enable-archs=i386 --disable-tests --enable-winegstreamer \
    --without-x --without-freetype --without-gstreamer --without-vulkan --without-alsa \
    --without-pulse --without-dbus --without-gnutls --without-fontconfig --without-cups \
    --without-sane --without-krb5 --without-usb --without-pcap --without-netapi \
    --without-unwind --without-wayland --without-ffmpeg > configure.log

mkdir -p "$out"
for module in "${MODULES[@]}"; do
    case "$module" in # programs carry their extension
        *.exe) file="$module" target="programs/${module%.exe}/i386-windows/$module" ;;
        *.ocx) file="$module" target="dlls/$module/i386-windows/$module" ;;
        *) file="$module.dll" target="dlls/$module/i386-windows/$module.dll" ;;
    esac
    make -j"$(nproc)" "$target"
    i686-w64-mingw32-strip -o "$out/$file" "$target"
    grep -q "Wine builtin DLL" "$out/$file"
    echo "Staged $file ($(stat -c %s "$out/$file") bytes)"
done
