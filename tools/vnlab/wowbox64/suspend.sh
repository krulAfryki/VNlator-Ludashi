#!/usr/bin/env bash
# Runs suspend.exe (suspend.c: threads that stop each other) on WoWBox64 builds under qemu + an ARM64 Wine (README.md).
# Usage: WINE_A64=<wine build dir> suspend.sh <work dir> <wowbox64.dll> ...
#   SECONDS_PER_MODE (10), MODES ("gc nest ctx fault term wake"), RUNS (1), PREFIX_ENV="VAR=x VAR=y", QEMU_A64, QEMU_CPU.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
if [ "${1:-}" != --inside ]; then exec unshare -U -r -m "$0" --inside "$@"; fi
shift
W=${WINE_A64:?path of the ARM64 Wine build}
work=$(mkdir -p "$1" && cd "$1" && pwd); shift
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/suspend.c" -o "$work/suspend.exe"
mount -t binfmt_misc none /proc/sys/fs/binfmt_misc
sed -n "/^:/{s,:/usr/[^:]*:,:${QEMU_A64:-/usr/libexec/qemu-binfmt/aarch64-binfmt-P}:,p;q}" /usr/lib/binfmt.d/qemu-aarch64.conf > /proc/sys/fs/binfmt_misc/register
# with SVE, qemu loses the XMM registers of a fault that is continued
export QEMU_CPU="${QEMU_CPU:-max,sve=off,sme=off}"
export QEMU_LD_PREFIX=/usr/aarch64-linux-gnu WINEDEBUG="${WINEDEBUG:--all}" WINEPREFIX="$work/pfx" \
  WINEDLLOVERRIDES="winemenubuilder.exe=d;mscoree=d;mshtml=d"
c="$WINEPREFIX/drive_c"
mkdir -p "$c/windows/system32" "$c/windows/syswow64" "$c/t" "$WINEPREFIX/dosdevices"
ln -sfn ../drive_c "$WINEPREFIX/dosdevices/c:"
ln -sfn / "$WINEPREFIX/dosdevices/z:"
for d in "$W"/dlls/*/aarch64-windows/*.dll; do cp "$d" "$c/windows/system32/"; done
for d in "$W"/dlls/*/i386-windows/*.dll; do cp "$d" "$c/windows/syswow64/"; done
cp "$work/suspend.exe" "$c/t/"
if [ -n "${PREFIX_ENV:-}" ]; then export $PREFIX_ENV; fi
read -ra modes <<< "${MODES:-gc nest ctx fault term wake}"
per=${SECONDS_PER_MODE:-10}
"$W/server/wineserver" -p60
trap '"$W/server/wineserver" -k || true' EXIT
for dll in "$@"; do
  cp "$dll" "$c/windows/system32/xtajit.dll"
  for r in $(seq "${RUNS:-1}"); do
    echo "=== $(basename "$dll") run $r ${PREFIX_ENV:-}"
    # the parent process watches each mode itself; the outer limit is for a parent that hangs
    timeout -k 5 $(( ${#modes[@]} * (per + 150) )) "$W/loader/wine" 'C:\t\suspend.exe' "$per" "${modes[@]}" 2>"$work/err.log" \
      | tr -d '\r' || echo "exit ${PIPESTATUS[0]}"
  done
done
