#!/usr/bin/env bash
# Builds wowbox64.dll (Box64's Windows-on-ARM WoW64 CPU for 32-bit programs) from the pinned
# box64 commit plus wowbox64-patches/*.patch, with a pinned llvm-mingw toolchain, and packs it
# like app/src/main/assets/wowbox64/wowbox64-0.4.4.tzst.
#
# Usage: build-wowbox64.sh <output.tzst> [--unpatched]
# Needs: git, cmake, ninja, python3, a host C compiler (configure only), curl, tar, zstd.
# WOWBOX64_CACHE (default: $RUNNER_TEMP or /tmp) keeps the toolchain download.
# The same script and patches give the same bytes.
set -euo pipefail

BOX64_URL=https://github.com/ptitSeb/box64
BOX64_COMMIT=37a6acf7ad84c411861ce776d7dd145f2c53784d   # main, "0.4.5"
LLVM_MINGW=20260311                                     # the release box64's own CI uses
SHA256_x86_64=7c091479d08b13d72aa75acce0ba85cadbc7e066f340afea42849eaf5a5a6cad

repo="$(cd "$(dirname "$0")/../.." && pwd)"
[ $# -ge 1 ] || { echo "usage: $0 <output.tzst> [--unpatched]" >&2; exit 2; }
out="$(mkdir -p "$(dirname "$1")" && cd "$(dirname "$1")" && pwd)/$(basename "$1")"
patched=1; [ "${2:-}" = --unpatched ] && patched=0

cache="${WOWBOX64_CACHE:-${RUNNER_TEMP:-/tmp}/wowbox64-cache}"
# A fixed build path: source paths feed the PE build ID, so this keeps builds bit-identical.
work="${WOWBOX64_WORK:-/tmp/wowbox64-build}"
mkdir "$work" 2>/dev/null || { echo "$work exists (another build is running, or remove it)" >&2; exit 1; }
trap 'rm -rf -- "$work"' EXIT

[ "$(uname -m)" = x86_64 ] || { echo "only the x86_64 host toolchain is pinned" >&2; exit 1; }
name="llvm-mingw-$LLVM_MINGW-ucrt-ubuntu-22.04-x86_64"
tc="$cache/$name"
if [ ! -x "$tc/bin/aarch64-w64-mingw32-clang" ]; then
  mkdir -p "$cache"
  curl -fL --retry 3 -o "$work/tc.tar.xz" \
    "https://github.com/mstorsjo/llvm-mingw/releases/download/$LLVM_MINGW/$name.tar.xz"
  echo "$SHA256_x86_64  $work/tc.tar.xz" | sha256sum -c -
  tar -xf "$work/tc.tar.xz" -C "$cache"
  rm "$work/tc.tar.xz"
fi

src="$work/box64"
git init -q "$src"
git -C "$src" fetch -q --depth 1 "$BOX64_URL" "$BOX64_COMMIT"
git -C "$src" -c advice.detachedHead=false checkout -q FETCH_HEAD
[ "$(git -C "$src" rev-parse HEAD)" = "$BOX64_COMMIT" ] || { echo "unexpected box64 commit" >&2; exit 1; }
# The build stamps __DATE__/__TIME__ and the PE header; use the commit's time.
SOURCE_DATE_EPOCH="$(git -C "$src" log -1 --format=%ct)"
export SOURCE_DATE_EPOCH
if [ $patched = 1 ]; then
  for p in "$repo"/wowbox64-patches/*.patch; do
    echo "applying $(basename "$p")"
    git -C "$src" apply --whitespace=nowarn "$p"
  done
fi

export PATH="$tc/bin:$PATH"
cmake -S "$src" -B "$src/b" -G Ninja -DWOW64=1 -DARM_DYNAREC=1 -DARM64=1 \
  -DCMAKE_BUILD_TYPE=RelWithDebInfo > "$work/cmake.log" 2>&1 || { tail -40 "$work/cmake.log"; exit 1; }
ninja -C "$src/b" -j"${WOWBOX64_JOBS:-$(nproc)}" wowbox64 > "$work/build.log" 2>&1 \
  || { grep -E -B3 -A10 'error|FAILED' "$work/build.log" | head -80; exit 1; }
dll="$work/wowbox64.dll"
cp "$src/b/wowbox64-prefix/src/wowbox64-build/wowbox64.dll" "$dll"
llvm-strip --strip-all "$dll"

# Sanity: the same shape as the DLL the app ships.
exports="$(llvm-readobj --coff-exports "$dll" | awk '$1=="Name:"{print $2}' | sort | tr '\n' ' ')"
expected="$(sed -n '/^EXPORTS/,$p' "$src/wine/wow64/wowbox64.def" | awk 'NR>1 && NF{print $1}' | sort | tr '\n' ' ')"
[ "$exports" = "$expected" ] || { echo "exports differ: $exports" >&2; exit 1; }
imports="$(llvm-readobj --coff-imports "$dll" | awk '$1=="Name:"{print $2}' | sort -u | tr '\n' ' ')"
[ "$imports" = "ntdll.dll wow64.dll " ] || { echo "unexpected imports: $imports" >&2; exit 1; }
llvm-readobj --file-headers "$dll" | grep -q IMAGE_FILE_MACHINE_ARM64 || { echo "not an ARM64 PE" >&2; exit 1; }
grep -qa 'Wine builtin DLL' "$dll" || { echo "builtin DLL marker missing" >&2; exit 1; }
size=$(stat -c %s "$dll")
[ "$size" -gt 3500000 ] && [ "$size" -lt 6000000 ] || { echo "unexpected size $size" >&2; exit 1; }

chmod 0660 "$dll"
tar -C "$work" --sort=name --owner=0 --group=0 --numeric-owner --mtime="@$SOURCE_DATE_EPOCH" \
  -cf - wowbox64.dll | zstd -q -19 -f -o "$out.tmp"
mv "$out.tmp" "$out"
echo "wowbox64.dll $size bytes sha256 $(sha256sum "$dll" | cut -d' ' -f1) -> $out"
