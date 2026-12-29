#!/usr/bin/env bash
# Runs smcthreads.exe (smcthreads.c: threads that run and rewrite the same code pages) on WoWBox64 builds under
# qemu + an ARM64 Wine (README.md).
# Usage: WINE_A64=<wine build dir> smcthreads.sh <work dir> <wowbox64.dll> ...
#   SECONDS_PER_MODE (10), MODES (all), RUNS (1), PREFIX_ENV="VAR=x VAR=y", QEMU_A64, QEMU_CPU,
#   SMC_THREADS (8, up to 32).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
if [ "${1:-}" != --inside ]; then exec unshare -U -r -m "$0" --inside "$@"; fi
shift
W=${WINE_A64:?path of the ARM64 Wine build}
work=$(mkdir -p "$1" && cd "$1" && pwd); shift
i686-w64-mingw32-gcc -O1 -march=i686 -msse2 -static "$here/smcthreads.c" -o "$work/smcthreads.exe"
mount -t binfmt_misc none /proc/sys/fs/binfmt_misc
sed -n "/^:/{s,:/usr/[^:]*:,:${QEMU_A64:-/usr/libexec/qemu-binfmt/aarch64-binfmt-P}:,p;q}" /usr/lib/binfmt.d/qemu-aarch64.conf > /proc/sys/fs/binfmt_misc/register
# qemu offers SVE and restores the vector registers from that part of a signal frame, so a change to the usual
# vector registers is lost and every continued fault corrupts them. Phones without SVE and real Linux do not.
export QEMU_CPU="${QEMU_CPU:-max,sve=off,sme=off}"
export QEMU_LD_PREFIX=/usr/aarch64-linux-gnu WINEDEBUG="${WINEDEBUG:--all}" WINEPREFIX="$work/pfx" \
  WINEDLLOVERRIDES="winemenubuilder.exe=d;mscoree=d;mshtml=d"
c="$WINEPREFIX/drive_c"
mkdir -p "$c/windows/system32" "$c/windows/syswow64" "$c/t" "$WINEPREFIX/dosdevices"
ln -sfn ../drive_c "$WINEPREFIX/dosdevices/c:"
ln -sfn / "$WINEPREFIX/dosdevices/z:"
for d in "$W"/dlls/*/aarch64-windows/*.dll; do cp "$d" "$c/windows/system32/"; done
for d in "$W"/dlls/*/i386-windows/*.dll; do cp "$d" "$c/windows/syswow64/"; done
cp "$work/smcthreads.exe" "$c/t/"
if [ -n "${PREFIX_ENV:-}" ]; then export $PREFIX_ENV; fi
per=${SECONDS_PER_MODE:-10}
"$W/server/wineserver" -p60
trap '"$W/server/wineserver" -k || true' EXIT
for dll in "$@"; do
  cp "$dll" "$c/windows/system32/xtajit.dll"
  for r in $(seq "${RUNS:-1}"); do
    echo "=== $(basename "$dll") run $r ${PREFIX_ENV:-}"
    # the parent process times each mode itself; the outer limit is for a parent that hangs
    timeout -k 5 $(( 18 * (per + 120) )) "$W/loader/wine" 'C:\t\smcthreads.exe' "$per" ${MODES:-} 2>>"$work/err.log" \
      | stdbuf -oL tr -d '\r' || echo "exit ${PIPESTATUS[0]}"
  done
done
