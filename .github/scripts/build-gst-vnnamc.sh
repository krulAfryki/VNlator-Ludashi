#!/usr/bin/env bash
# Builds the vnnamc GStreamer plugin (Android MediaCodec hardware video decoders) for
# arm64 Android against the GStreamer/GLib libraries shipped in the bundled imagefs, runs
# its host tests, and stages it as app/src/main/assets/gst_plugins/libgstvnnamc.so.
# The app installs it only when "Hardware video decoding" is enabled (HwVideoDecode.java).
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/../.." && pwd)"
src="$repo_root/app/src/main/cpp/gst-vnnamc"
work="${RUNNER_TEMP:-/tmp}/gst-vnnamc"
assets="$repo_root/app/src/main/assets"
out="$assets/gst_plugins"
mkdir -p "$work" "$out"

# Headers: GStreamer/GLib dev packages of the build host. The ABI is forward compatible
# (built against 1.24/2.80 headers, runs on the imagefs' 1.26.1/2.84.1), and glibconfig.h
# of an LP64 little-endian host matches arm64 Android.
if ! pkg-config --exists gstreamer-video-1.0 gstreamer-app-1.0; then
    sudo apt-get install -y -q libgstreamer1.0-dev libgstreamer-plugins-base1.0-dev
fi

# 1. Host tests against the fake MediaCodec (all output layouts).
host="$work/host"; mkdir -p "$host/plugins"
gcc -std=c11 -O1 -g -Wall -Wextra -Werror -Wno-missing-field-initializers -fPIC -shared \
    -o "$host/plugins/libgstvnnamc.so" "$src/gstvnnamc.c" \
    $(pkg-config --cflags --libs gstreamer-1.0 gstreamer-video-1.0) -ldl
gcc -std=c11 -Wall -Wextra -fPIC -shared -o "$host/fake_mediandk.so" "$src/tests/fake_mediandk.c"
gcc -std=c11 -Wall -Wextra -o "$host/test_vnnamc" "$src/tests/test_vnnamc.c" \
    $(pkg-config --cflags --libs gstreamer-1.0 gstreamer-video-1.0 gstreamer-app-1.0)
for layout in nv12 qcom32m i420 imagedata p010; do
    rm -f "$host/registry.bin"
    GST_REGISTRY="$host/registry.bin" GST_PLUGIN_PATH="$host/plugins" \
        VNN_MEDIANDK="$host/fake_mediandk.so" FAKE_AMC_LAYOUT="$layout" \
        timeout 120 "$host/test_vnnamc"
done

# 2. Device libraries to link against, from the bundled imagefs (pinned).
imagefs="$assets/imagefs.tar.zst"
if [ ! -f "$imagefs" ]; then
    parts=(
        "ea6d2851be15772e3966447606f91df77a5902cc29fcf2fdccda5f6355b5f616 99614720"
        "910ad6e10e2015b0aae7e2e4e12322784ba85486fb9ded992b2369c9bc2e56cc 93810529"
    )
    : > "$imagefs.part"
    for i in 0 1; do
        read -r sha size <<< "${parts[$i]}"
        part="$work/imagefs.$i"
        curl -sS --fail --location --retry 3 --retry-all-errors --connect-timeout 30 --max-time 900 \
            "https://raw.githubusercontent.com/Other-backup/winlator-imagefs-v2/main/imagefs.tar.zst.0$i" -o "$part"
        if [ "$(stat -c %s "$part")" != "$size" ] || ! echo "$sha  $part" | sha256sum --check --status; then
            echo "::error::imagefs part $i changed upstream (size/SHA-256 mismatch); update the pins in $0"
            exit 1
        fi
        cat "$part" >> "$imagefs.part"; rm -f "$part"
    done
    mv "$imagefs.part" "$imagefs" # Gradle's downloadImageFS skips an existing file
fi
sysroot="$work/sysroot"; rm -rf "$sysroot"; mkdir -p "$sysroot"
zstd -dc "$imagefs" | tar -x -C "$sysroot" --wildcards \
    'usr/lib/libgstreamer-1.0.so*' 'usr/lib/libgstbase-1.0.so*' 'usr/lib/libgstvideo-1.0.so*' \
    'usr/lib/libglib-2.0.so*' 'usr/lib/libgobject-2.0.so*'
lib="$sysroot/usr/lib"

# 3. Cross-compile with the NDK. -z defs: every symbol must exist in the device libraries.
ndk="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}"
clang="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
strip="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
[ -x "$clang" ] || { echo "::error::Android NDK not found (ANDROID_NDK_LATEST_HOME/ANDROID_NDK_HOME)"; exit 1; }
"$clang" --target=aarch64-linux-android28 -std=c11 -O2 -fPIC -shared \
    -Wall -Wextra -Werror -Wno-missing-field-initializers \
    -I/usr/include/gstreamer-1.0 -I/usr/include/glib-2.0 -I/usr/lib/x86_64-linux-gnu/glib-2.0/include \
    -Wl,-z,defs -Wl,-z,max-page-size=16384 -Wl,-soname,libgstvnnamc.so \
    -o "$out/libgstvnnamc.so" "$src/gstvnnamc.c" \
    "$lib/libgstvideo-1.0.so.0" "$lib/libgstbase-1.0.so.0" "$lib/libgstreamer-1.0.so.0" \
    "$lib/libgobject-2.0.so.0" "$lib/libglib-2.0.so.0" -ldl
"$strip" --strip-unneeded "$out/libgstvnnamc.so"
readelf -d "$out/libgstvnnamc.so" | grep NEEDED
echo "Staged libgstvnnamc.so ($(stat -c %s "$out/libgstvnnamc.so") bytes)"
