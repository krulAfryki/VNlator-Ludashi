#!/usr/bin/env bash
# Builds everything the "Windows reference" run needs: our probes and repros, VNprobe with its clips,
# and Wine's conformance tests from the patched 11.9 source. The same output runs on Windows
# (run.ps1) and in the lab (run-lab.sh), and compare.py diffs the two.
#   tools/winref/build.sh <outdir> [probes|winetests|all]
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
out="$(mkdir -p "${1:?output dir}" && cd "$1" && pwd)"
what="${2:-all}"
CC32="${CC32:-i686-w64-mingw32-gcc}"
CXX32="${CXX32:-i686-w64-mingw32-g++}"
WINDRES="${WINDRES:-i686-w64-mingw32-windres}"
# DLLs whose Wine tests run: every patched module that has tests, plus the ones VNs lean on.
TEST_DLLS="quartz qasf evr wmp winmm gdi32 user32 gdiplus mfreadwrite mciqtz32 msvfw32 msrle32 msvidc32 \
ddraw amstream mf mfplat dmime dmusic dmloader dswave msvcrt comctl32 dsound d3d9 kernel32 imm32 msacm32 \
avifil32 windowscodecs dwrite oleaut32 ole32 advapi32 shell32 shlwapi msvfw32 version"

LIBS="-lole32 -loleaut32 -luuid -lstrmiids -ldxguid -lddraw -ld3d9 -lmfplat -lmfreadwrite -lmfuuid -lmf \
-lwinmm -lgdiplus -lgdi32 -luser32 -limm32 -lversion -lmsacm32 -lvfw32 -lshell32 -ladvapi32"

build_probes() {
    mkdir -p "$out/probes"
    printf '1 24 "%s"\n' "$here/ja.manifest" > "$out/ja.rc"
    "$WINDRES" "$out/ja.rc" "$out/ja.res.o"
    local f n flags
    for f in "$here"/probes/*.c "$here"/probes/*.cpp "$repo"/tools/vnlab/repro/{ui-drawtext-cjk,ui-edit-ansi-limit,ui-listbox-long,ddraw-vblank,ddraw-ckey-switch,rv-mci-replay,base-fscanf-null,base-crt-locale,font-metrics}.c \
             "$repo"/tools/vnlab/repro/{gm-gdiplus-nest,gm-gdiplus-layerex,gm-mfreadwrite-seek-after-eos,wmv-seek-hang,ds-pace}.cpp; do
        [ -f "$f" ] || continue
        n="$(basename "${f%.*}")"
        flags="-O1 -static -finput-charset=utf-8"
        grep -q 'wmain\|wWinMain' "$f" && flags="$flags -municode"
        case "$f" in *.cpp) "$CXX32" $flags "$f" "$out/ja.res.o" -o "$out/probes/$n.exe" $LIBS || echo "BUILD FAILED $n" | tee -a "$out/build-errors.txt" ;;
                     *) "$CC32" $flags "$f" "$out/ja.res.o" -o "$out/probes/$n.exe" $LIBS || echo "BUILD FAILED $n" | tee -a "$out/build-errors.txt" ;;
        esac
    done
    # VNprobe writes its own log file; clips come from media.sh (skipped when already there).
    bash "$repo/tools/vnprobe/build.sh" "$out/vnprobe" > "$out/vnprobe-build.log" 2>&1 \
        || { tail -30 "$out/vnprobe-build.log"; echo "BUILD FAILED vnprobe" >> "$out/build-errors.txt"; }
    cp "$here/forf.bat" "$here/tests.list" "$here/run.ps1" "$out/"
}

build_winetests() {
    local work="${WINE_WORK:-${RUNNER_TEMP:-/tmp}/winref-wine}" d
    if [ ! -d "$work/wine" ]; then
        mkdir -p "$work"
        git clone -q --depth 1 --branch wine-11.9 https://github.com/wine-mirror/wine "$work/wine"
        for p in "$repo"/wine-patches/*/*.patch; do git -C "$work/wine" apply "$p"; done
    fi
    mkdir -p "$work/build" "$out/winetests"
    ( cd "$work/build"
      [ -f Makefile ] || "$work/wine/configure" --enable-archs=i386 --enable-winegstreamer \
          --without-x --without-freetype --without-gstreamer --without-vulkan --without-alsa \
          --without-pulse --without-dbus --without-gnutls --without-fontconfig --without-cups \
          --without-sane --without-krb5 --without-usb --without-pcap --without-netapi \
          --without-unwind --without-wayland --without-ffmpeg ${CCACHE:+CC="ccache gcc" i386_CC="ccache $CC32"} > configure.log
      for d in $(echo $TEST_DLLS | tr ' ' '\n' | sort -u); do
          [ -d "$work/wine/dlls/$d/tests" ] || continue
          if make -j"$(nproc)" "dlls/$d/tests/i386-windows/${d}_test.exe" > "make-$d.log" 2>&1; then
              "${STRIP32:-i686-w64-mingw32-strip}" -o "$out/winetests/${d}_test.exe" "dlls/$d/tests/i386-windows/${d}_test.exe"
          else
              tail -15 "make-$d.log"; echo "BUILD FAILED winetest $d" >> "$out/build-errors.txt"
          fi
      done )
}

[ "$what" = winetests ] || build_probes
[ "$what" = probes ] || build_winetests
du -sh "$out"; cat "$out/build-errors.txt" 2>/dev/null || true
