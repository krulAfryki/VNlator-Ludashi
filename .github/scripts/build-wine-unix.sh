#!/usr/bin/env bash
# EXPERIMENTAL: builds Wine's winegstreamer.so (the unix side) for Android from wine-11.9 +
# wine-unix-patches/ and stages it in app/src/main/assets/wine_unix/. The app uses it only for a
# container or shortcut with the environment variable VN_UNIX_LIBS=1, and only when the installed
# library is the exact one it replaces (hashes in manifest.json). Never run on a device yet.
#
# The runtime's unix side was built by others (NDK r27d, API 28, Termux libraries, GameNative
# patches). winegstreamer has no Android patches and no wineserver calls, so it can be rebuilt on
# its own; ntdll.so, win32u.so, winex11.so and wineserver cannot yet (esync and Android patches
# of unknown revision), see tools/vnlab/research/night/unix.md.
#
# Needs: Android NDK (ANDROID_NDK_HOME), gcc, flex, bison, mingw-w64 (i686),
#        libgstreamer1.0-dev libgstreamer-plugins-base1.0-dev libglib2.0-dev (headers only), zstd.
set -euo pipefail

WINE_TAG="wine-11.9"
RUNTIME_ID="wine-11.9-arm64ec"
# SHA-256 of the library in the runtime of app/build.gradle (downloadBundledWine).
SHIPPED_SHA256_winegstreamer="${SHIPPED_SHA256_winegstreamer:-0ef16c96b985730ef3765fccfc648f35faea17eb06f58c60e17a1124f555e15f}"

repo_root="$(cd "$(dirname "$0")/../.." && pwd)"
work="${RUNNER_TEMP:-/tmp}/wine-unix-build"
out="$repo_root/app/src/main/assets/wine_unix/$RUNTIME_ID"
ndk="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:?set ANDROID_NDK_HOME}}"
tc="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
jobs="${JOBS:-$(nproc)}"

rm -rf "$work" && mkdir -p "$work"/{tools,build,inc,sysroot}

for attempt in 1 2 3; do
    rm -rf "$work/wine"
    timeout 600 git clone -q --depth 1 --branch "$WINE_TAG" "${WINE_GIT:-https://github.com/wine-mirror/wine}" "$work/wine" && break
    [ "$attempt" = 3 ] && { echo "::error::wine clone failed"; exit 1; }
    sleep 15
done
for patch in "$repo_root"/wine-unix-patches/*/*.patch; do
    echo "Applying $(basename "$patch")"
    git -C "$work/wine" apply --verbose "$patch"
done

# Libraries to link against: the app's ImageFS (the same download as downloadImageFS).
if [ -n "${IMAGEFS_LIB:-}" ]; then
    cp -a "$IMAGEFS_LIB"/. "$work/sysroot/"
else
    for i in 00 01; do
        curl -fsSL --retry 3 -o "$work/imagefs.$i" \
            "https://raw.githubusercontent.com/Other-backup/winlator-imagefs-v2/main/imagefs.tar.zst.$i"
    done
    cat "$work"/imagefs.0* | zstd -dc | tar -x -C "$work/sysroot" --wildcards 'usr/lib/lib*.so*'
    rm -f "$work"/imagefs.0*
    mv "$work"/sysroot/usr/lib/* "$work/sysroot/"
    rm -rf "$work/sysroot/usr"
fi
rm -f "$work"/sysroot/{libc,libm,libdl}.so   # the NDK's

# GLib/GStreamer headers of the build machine: their API is the same as the ImageFS libraries';
# the generated config headers only differ in things that are equal on every 64-bit little-endian
# Linux.
multiarch="/usr/lib/x86_64-linux-gnu"
cp -r /usr/include/gstreamer-1.0 /usr/include/glib-2.0 "$work/inc/"
cp "$multiarch/glib-2.0/include/glibconfig.h" "$work/inc/glib-2.0/"
[ -d "$multiarch/gstreamer-1.0/include" ] && cp -r "$multiarch/gstreamer-1.0/include/." "$work/inc/gstreamer-1.0/"

# Wine's build tools for this machine.
(cd "$work/tools" && "$work/wine/configure" --without-x --without-freetype --without-gstreamer \
    --without-vulkan --without-wayland --without-alsa --without-pulse --without-dbus \
    --without-gnutls --without-fontconfig --without-cups --without-sane --without-krb5 \
    --without-usb --without-pcap --without-netapi --without-unwind --without-ffmpeg \
    --enable-win64 > configure.log && make -j"$jobs" __tooldeps__ > make.log)

cd "$work/build"
export PATH="$tc:$PATH"
"$work/wine/configure" --host=aarch64-linux-android --with-wine-tools="$work/tools" \
    CC="$tc/aarch64-linux-android28-clang" CXX="$tc/aarch64-linux-android28-clang++" \
    CFLAGS="-O2" PKG_CONFIG=false \
    LDFLAGS="-L$work/sysroot -Wl,-rpath=/data/data/com.termux/files/usr/lib -Wl,-z,max-page-size=16384" \
    GSTREAMER_CFLAGS="-I$work/inc/gstreamer-1.0 -I$work/inc/glib-2.0" \
    GSTREAMER_LIBS="-lgstgl-1.0 -lgstapp-1.0 -lgstvideo-1.0 -lgstaudio-1.0 -lglib-2.0 -lgobject-2.0 -lgio-2.0 -lgsttag-1.0 -lgstbase-1.0 -lgstreamer-1.0" \
    --with-mingw=clang --with-gstreamer --disable-tests --without-x --without-freetype \
    --without-vulkan --without-wayland --without-alsa --without-pulse --without-dbus \
    --without-gnutls --without-fontconfig --without-cups --without-sane --without-krb5 \
    --without-usb --without-pcap --without-netapi --without-unwind --without-ffmpeg \
    --without-sdl --without-opengl --without-oss --without-udev --without-v4l2 > configure.log
make -j"$jobs" dlls/winegstreamer/winegstreamer.so > make.log
"$tc/llvm-strip" --strip-debug dlls/winegstreamer/winegstreamer.so
lib="$work/build/dlls/winegstreamer/winegstreamer.so"

# It must still fit the runtime: same exports, a call table of the same size, known dependencies.
exports="$("$tc/llvm-nm" -D --defined-only "$lib" | awk '{print $3}' | sort | tr '\n' ' ')"
[ "$exports" = "__wine_unix_call_funcs __wine_unix_call_wow64_funcs " ] || { echo "::error::exports: $exports"; exit 1; }
"$tc/llvm-readelf" --dyn-syms -W "$lib" | awk '$8 ~ /^__wine_unix_call/ && $3 != 296 {bad=1; print} END {exit bad}' \
    || { echo "::error::call table size changed (PE and unix side no longer match)"; exit 1; }
for need in $("$tc/llvm-readelf" -d "$lib" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do
    case "$need" in ntdll.so|libc.so|libdl.so) ;;
        *) [ -e "$work/sysroot/$need" ] || { echo "::error::$need is not in the ImageFS"; exit 1; } ;;
    esac
done
python3 -I "$repo_root/.github/scripts/elf-align-check.py" "$work/build/dlls/winegstreamer"

rel="lib/wine/aarch64-unix/winegstreamer.so"
rm -rf "$out" && mkdir -p "$out/$(dirname "$rel")"
cp "$lib" "$out/$rel"
printf '{"files":[{"file":"%s","sha256":"%s","sha256_new":"%s"}]}\n' "$rel" \
    "$SHIPPED_SHA256_winegstreamer" "$(sha256sum "$out/$rel" | cut -d' ' -f1)" > "$out/manifest.json"
echo "Staged $rel ($(stat -c %s "$out/$rel") bytes)"; cat "$out/manifest.json"
