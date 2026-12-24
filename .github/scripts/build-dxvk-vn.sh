#!/usr/bin/env bash
# Builds DXVK 2.3.1 + dxvk-patches/*.patch + the d3d8 front end of DXVK 2.4.1 and packs it like
# app/src/main/assets/dxwrapper/dxvk-2.3.1.tzst (system32 = x86_64, syswow64 = i386), with d3d8.dll in addition.
#
# Usage: build-dxvk-vn.sh <output.tzst> [--unpatched]
# Needs: git, meson, ninja, glslangValidator, mingw-w64 (i686 and x86_64 g++), tar, zstd.
set -euo pipefail

DXVK_URL=https://github.com/doitsujin/dxvk
DXVK_COMMIT=037d0fa1ad093065b18dad968d5898cbcd143e0e    # tag v2.3.1
D3D8_COMMIT=0cf05780abd7250c2cd713b7749cf32180157cf5    # tag v2.4.1, src/d3d8 only

repo="$(cd "$(dirname "$0")/../.." && pwd)"
[ $# -ge 1 ] || { echo "usage: $0 <output.tzst> [--unpatched]" >&2; exit 2; }
out="$(mkdir -p "$(dirname "$1")" && cd "$(dirname "$1")" && pwd)/$(basename "$1")"
patched=1; [ "${2:-}" = --unpatched ] && patched=0

work="${DXVK_WORK:-/tmp/dxvk-vn-build}"
mkdir "$work" 2>/dev/null || { echo "$work exists (another build is running, or remove it)" >&2; exit 1; }
trap 'rm -rf -- "$work"' EXIT

src="$work/dxvk"
git init -q "$src"
git -C "$src" fetch -q --depth 1 "$DXVK_URL" "$DXVK_COMMIT"
git -C "$src" -c advice.detachedHead=false checkout -q FETCH_HEAD
[ "$(git -C "$src" rev-parse HEAD)" = "$DXVK_COMMIT" ] || { echo "unexpected DXVK commit" >&2; exit 1; }
git -C "$src" submodule update -q --init --depth 1
SOURCE_DATE_EPOCH="$(git -C "$src" log -1 --format=%ct)"
export SOURCE_DATE_EPOCH

if [ $patched = 1 ]; then
  git -C "$src" fetch -q --depth 1 "$DXVK_URL" "$D3D8_COMMIT"
  git -C "$src" checkout -q "$D3D8_COMMIT" -- src/d3d8
  for p in "$repo"/dxvk-patches/*.patch; do
    echo "applying $(basename "$p")"
    git -C "$src" apply --whitespace=nowarn "$p"
  done
fi

pkg="$work/pkg"
for arch in 64:system32 32:syswow64; do
  bits=${arch%:*}; dir=${arch#*:}
  # As in DXVK's package-release.sh.
  meson setup --cross-file "$src/build-win$bits.txt" --buildtype release --strip -Db_ndebug=false \
    "$src" "$work/b$bits" > "$work/setup$bits.log" 2>&1 || { tail -40 "$work/setup$bits.log"; exit 1; }
  ninja -C "$work/b$bits" -j"${DXVK_JOBS:-$(nproc)}" > "$work/build$bits.log" 2>&1 \
    || { grep -E -B3 -A10 'error|FAILED' "$work/build$bits.log" | head -80; exit 1; }
  mkdir -p "$pkg/$dir"
  dlls="d3d9 d3d10core d3d11 dxgi"
  [ $patched = 1 ] && dlls="d3d8 $dlls"
  for d in $dlls; do
    cp "$(find "$work/b$bits/src" -name "$d.dll")" "$pkg/$dir/$d.dll"
    [ "$bits" = 64 ] && strip=x86_64-w64-mingw32-strip || strip=i686-w64-mingw32-strip
    $strip --strip-all "$pkg/$dir/$d.dll"
  done
done

find "$pkg" -type f -exec chmod 0660 {} +
tar -C "$pkg" --sort=name --owner=0 --group=0 --numeric-owner --mtime="@$SOURCE_DATE_EPOCH" \
  -cf - system32 syswow64 | zstd -q -19 -f -o "$out.tmp"
mv "$out.tmp" "$out"
find "$pkg" -type f -printf '%P %s bytes\n' | sort
echo "-> $out ($(stat -c %s "$out") bytes)"
