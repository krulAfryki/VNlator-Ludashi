#!/usr/bin/env bash
# Shrinks the two biggest APK assets without changing what runs:
#  - Wine 11.9 arm64ec (.wcp, 239 MB): its PE DLLs ship with full DWARF debug info (2.2 GB
#    unpacked). Strip debug sections + COFF symbols (llvm-strip), verify that every stripped DLL
#    is byte-identical in all loaded sections (pe-compare.py), drop static import libraries (*.a).
#    Unix-side .so files stay untouched (assets/wine_binary_patches hash-guards them).
#  - ImageFS (193 MB): strip debug info from ELF files (--strip-debug keeps symbols), drop docs,
#    man/info pages, message translations, headers and unused encoder command-line tools.
# Writes app/src/main/assets/{wine-11.9-arm64ec.tar.xz,imagefs.tar.zst} plus a .slim marker
# (SHA-256 of the result) that app/build.gradle accepts in place of the upstream checksum.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
assets="$root/app/src/main/assets"
work="${RUNNER_TEMP:-/tmp}/slim-assets"
rm -rf "$work"; mkdir -p "$work"

strip_tool=""
for c in llvm-strip $(ls /usr/bin/llvm-strip-* 2>/dev/null | sort -V -r) \
         "${ANDROID_NDK_LATEST_HOME:-/nonexistent}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"; do
  if command -v "$c" >/dev/null 2>&1; then strip_tool="$c"; break; fi
done
[ -n "$strip_tool" ] || { echo "llvm-strip not found" >&2; exit 1; }
echo "using $strip_tool"

fetch() { # url output
  for attempt in 1 2 3 4; do
    curl -fsSL --retry 3 --connect-timeout 30 -o "$2" "$1" && return 0
    echo "download attempt $attempt failed: $1"; sleep $((attempt * 5))
  done
  return 1
}

# ---- Wine runtime ----
wine_url="https://github.com/nicholasx417/WinNative-Components/releases/download/Wine/wine-11.9-arm64ec.wcp"
wine_sha="a20b6726c0a609ad7521c65f37d14c856ee9672a49e87483dde442bb6e41a1f8"
fetch "$wine_url" "$work/wine.wcp"
echo "$wine_sha  $work/wine.wcp" | sha256sum -c -
mkdir -p "$work/wine" "$work/wine-orig"
tar -xJf "$work/wine.wcp" -C "$work/wine"
rm -f "$work/wine.wcp"
find "$work/wine/lib" -name '*.a' -type f -delete
pairs=()
while IFS= read -r -d '' f; do
  [ "$(head -c2 "$f")" = "MZ" ] || continue
  rel="${f#"$work/wine/"}"
  mkdir -p "$work/wine-orig/$(dirname "$rel")"
  cp -p "$f" "$work/wine-orig/$rel"
  "$strip_tool" --strip-all "$f"
  pairs+=("$work/wine-orig/$rel" "$f")
done < <(find "$work/wine/lib/wine/aarch64-windows" "$work/wine/lib/wine/i386-windows" -type f -print0)
python3 -I "$root/.github/scripts/pe-compare.py" "${pairs[@]}"
rm -rf "$work/wine-orig"
# The app's byte patches only apply to files they know: a new strip tool must not disable them.
python3 -I "$root/.github/scripts/check-binary-patches.py" "$assets/wine_binary_patches/wine-11.9-arm64ec.json" "$work/wine"
du -sh "$work/wine"
(cd "$work/wine" && tar -cf - $(ls -A)) | xz -9 -T0 > "$assets/wine-11.9-arm64ec.tar.xz"
sha256sum "$assets/wine-11.9-arm64ec.tar.xz" | cut -d' ' -f1 > "$assets/wine-11.9-arm64ec.tar.xz.slim"
ls -la "$assets/wine-11.9-arm64ec.tar.xz"
rm -rf "$work/wine"

# ---- ImageFS ----
for i in 00 01; do
  fetch "https://raw.githubusercontent.com/Other-backup/winlator-imagefs-v2/main/imagefs.tar.zst.$i" "$work/imagefs.$i"
done
cat "$work/imagefs.00" "$work/imagefs.01" > "$work/imagefs.tar.zst"
rm -f "$work/imagefs.00" "$work/imagefs.01"
mkdir -p "$work/img"
zstd -dc "$work/imagefs.tar.zst" | tar -x -C "$work/img"
rm -f "$work/imagefs.tar.zst"
cd "$work/img"
# Some bionic libraries carry a LOAD segment that was appended after linking (patchelf-style
# .dynstr/.note.android.ident at a 64 KB aligned address). llvm-strip packs that segment down
# to an unaligned file offset, and Android's linker then refuses the library (p_offset and
# p_vaddr not congruent): libX11, libpulse, libandroid-* etc. broke every container in build 41.
# Keep the original whenever stripping changes any program header.
phdrs() { readelf -lW "$1" 2>&1 | sed -n '/Program Headers/,/^$/p'; }
stripped=0; kept=0
while IFS= read -r -d '' f; do
  if [ "$(head -c4 "$f" | od -An -tx1 | tr -d ' \n')" = "7f454c46" ]; then
    cp -p "$f" "$work/orig.elf"
    before="$(phdrs "$f")"
    if "$strip_tool" --strip-debug "$f" 2>/dev/null && [ "$(phdrs "$f")" = "$before" ]; then
      stripped=$((stripped + 1))
    else
      cp -p "$work/orig.elf" "$f"; kept=$((kept + 1)); echo "kept unstripped: $f"
    fi
  fi
done < <(find . -type f -size +4k -print0)
rm -f "$work/orig.elf"
echo "ELF files stripped: $stripped, kept original: $kept"
python3 -I "$root/.github/scripts/elf-align-check.py" .
rm -rf usr/share/doc usr/share/man usr/share/info usr/share/gtk-doc usr/include usr/lib/pkgconfig usr/lib/cmake
find usr/share/locale -mindepth 1 -maxdepth 1 -type d -exec rm -rf {} + 2>/dev/null || true
rm -f usr/bin/rsvg-convert usr/bin/rubberband usr/bin/rubberband-r3 usr/bin/x264 usr/bin/aomenc usr/bin/aomdec \
      usr/bin/fftw-wisdom usr/lib/libVkLayer_api_dump.so
du -sh .
tar -cf - $(ls -A) | zstd -19 -T0 -q > "$assets/imagefs.tar.zst"
sha256sum "$assets/imagefs.tar.zst" | cut -d' ' -f1 > "$assets/imagefs.tar.zst.slim"
ls -la "$assets/imagefs.tar.zst"
cd "$root"; rm -rf "$work"
