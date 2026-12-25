#!/usr/bin/env bash
# Runs VNprobe's seh.* and cpu.* tests on WoWBox64 builds under qemu + an ARM64 Wine (README.md).
# Usage: WINE_A64=<wine build dir> run.sh <work dir> <wowbox64.dll> ...   (PREFIX_ENV="VAR=x VAR=y" for settings)
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
if [ "${1:-}" != --inside ]; then exec unshare -U -r -m "$0" --inside "$@"; fi
shift
W=${WINE_A64:?path of the ARM64 Wine build}
work=$(mkdir -p "$1" && cd "$1" && pwd); shift
i686-w64-mingw32-g++ -O2 -std=gnu++17 -D__USE_MINGW_ANSI_STDIO=1 -mconsole -static -I"$here/../../vnprobe" \
  "$here/runner.cpp" "$here"/../../vnprobe/cpu_tests.cpp "$here"/../../vnprobe/cpu_x87_tests.cpp -o "$work/cpu.exe"
# qemu only inside this namespace
mount -t binfmt_misc none /proc/sys/fs/binfmt_misc
# QEMU_A64: another qemu-aarch64. qemu 8.2 writes STLUR with a negative offset to a wrong address (README.md).
sed -n "/^:/{s,:/usr/[^:]*:,:${QEMU_A64:-/usr/libexec/qemu-binfmt/aarch64-binfmt-P}:,p;q}" /usr/lib/binfmt.d/qemu-aarch64.conf > /proc/sys/fs/binfmt_misc/register
export QEMU_CPU="${QEMU_CPU:-max,sve=off,sme=off}"    # with SVE, qemu loses XMM registers on continued faults
export QEMU_LD_PREFIX=/usr/aarch64-linux-gnu WINEDEBUG=-all WINEPREFIX="$work/pfx" \
  WINEDLLOVERRIDES="winemenubuilder.exe=d;mscoree=d;mshtml=d"
c="$WINEPREFIX/drive_c"
mkdir -p "$c/windows/system32" "$c/windows/syswow64" "$c/t" "$WINEPREFIX/dosdevices"
ln -sfn ../drive_c "$WINEPREFIX/dosdevices/c:"
ln -sfn / "$WINEPREFIX/dosdevices/z:"
for d in "$W"/dlls/*/aarch64-windows/*.dll; do cp "$d" "$c/windows/system32/"; done
for d in "$W"/dlls/*/i386-windows/*.dll; do cp "$d" "$c/windows/syswow64/"; done
cp "$work/cpu.exe" "$c/t/"
if [ -n "${PREFIX_ENV:-}" ]; then export $PREFIX_ENV; fi
"$W/server/wineserver" -p60
for dll in "$@"; do
  cp "$dll" "$c/windows/system32/xtajit.dll"
  echo "=== $dll ${PREFIX_ENV:-}"
  # Windows paths only: without wineboot.exe a Unix path does not start.
  for t in $(timeout -k 5 60 "$W/loader/wine" 'C:\t\cpu.exe' 2>/dev/null | tr -d '\r'); do
    out=$(timeout -k 5 30 "$W/loader/wine" 'C:\t\cpu.exe' "$t" 2>/dev/null | tr -d '\r' | grep '^\[[PWFIS]' || true)
    echo "${out:-[CRASH/HANG] $t}"
  done
done
"$W/server/wineserver" -k || true
