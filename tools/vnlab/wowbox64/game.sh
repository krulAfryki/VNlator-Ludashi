#!/usr/bin/env bash
# Runs a game with its x86 code translated by a wowbox64.dll, on an ARM64 Wine under qemu
# (README.md). Screenshots, input script and summary come from ../run.sh.
#
#   WINE_A64=<work>/wine game.sh [game.sh options] [run.sh options] game.exe [args]
#
#   --dll FILE       wowbox64.dll or the app's .tzst (default: the app's stock 0.4.4)
#   --preset NAME    Box64 preset as the app sends it: tso (default, "Performance (TSO)"),
#                    perf, compat or none
#   --box VAR=VALUE  one more or another BOX64_ value (repeatable; the dot is added)
#   --boxlog         WoWBox64's own log in wine.log
# Default locale is ja (the app sets it for Japanese games); a later --locale wins.
# Prefixes are named after --prefix with "-a64" added. Speed here says nothing about a phone.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
lab="$here/.."
repo="$here/../../.."
if [ "${1:-}" != --inside ]; then
    # qemu is registered only inside this private namespace
    exec unshare -U -r -m "$0" --inside "$@"
fi
shift
: "${WINE_A64:?the ARM64 Wine from build-wine-a64.sh}"
. "$lab/lib.sh"

dll=""; preset=tso; boxlog=0; prefix=default; desktop=1280x720; box=(); pass=()
while [ $# -gt 0 ]; do
    case "$1" in
        --dll) dll="$(readlink -f "$2")"; shift ;;
        --preset) preset="$2"; shift ;;
        --box) box+=("$2"); shift ;;
        --boxlog) boxlog=1 ;;
        --prefix) prefix="$2"; shift ;;
        --desktop) desktop="$2"; pass+=("$1" "$2"); shift ;;
        --winedebug|--timeout|--shot-every|--keys|--keys-file|--cwd|--results|--env|--locale) pass+=("$1" "$2"); shift ;;
        --host-fonts) pass+=("$1") ;;
        -h|--help) sed -n '2,15p' "$0"; exit 0 ;;
        --) shift; break ;;
        -*) echo "unknown option $1" >&2; exit 2 ;;
        *) break ;;
    esac
    shift
done
[ $# -gt 0 ] || { sed -n '2,6p' "$0"; exit 2; }

# -cpu max: the features of a current phone core (LRCPC2 among them), which newer builds use.
export QEMU_LD_PREFIX=/usr/aarch64-linux-gnu QEMU_CPU="${QEMU_CPU:-max}"
mount -t binfmt_misc none /proc/sys/fs/binfmt_misc
# QEMU_A64: another qemu-aarch64. qemu 8.2 writes STLUR with a negative offset to a wrong address (README.md).
sed -n "/^:/{s,:/usr/[^:]*:,:${QEMU_A64:-/usr/libexec/qemu-binfmt/aarch64-binfmt-P}:,p;q}" /usr/lib/binfmt.d/qemu-aarch64.conf > /proc/sys/fs/binfmt_misc/register

prefix="$prefix-a64"
pfx="$VNLAB_TMP/prefixes/$prefix"

# The emulator DLL of this run: Wine's ARM64 wow64.dll loads xtajit.dll for x86.
tmp="$(mktemp -d)"; trap 'rm -rf -- "$tmp"' EXIT
stock="$repo/app/src/main/assets/wowbox64/wowbox64-0.4.4.tzst"
unpack() { mkdir -p "$tmp/$2"; tar --no-same-owner --zstd -xf "$1" -C "$tmp/$2"; find "$tmp/$2" -name wowbox64.dll | head -1; }
given="$(basename -- "${dll:-}")"
dll="${dll:-$stock}"
if [[ "$dll" == *.tzst ]]; then dll="$(unpack "$dll" run)"; fi

# A new prefix has an empty syswow64 here (no 32-bit program can start without an emulator DLL in
# place), so put the i386 DLLs and the stock emulator there and let Wine update the prefix once.
if [ ! -f "$pfx/.vnlab-a64" ]; then
    "$lab/prefix.sh" "$prefix" --wine "$WINE_A64" --desktop "$desktop"
    mkdir -p "$pfx/drive_c/windows/syswow64"
    cp -L --remove-destination "$WINE_A64"/lib/wine/i386-windows/* "$pfx/drive_c/windows/syswow64/"
    cp --remove-destination "$(unpack "$stock" stock)" "$pfx/drive_c/windows/system32/xtajit.dll"
    ( export WINEPREFIX="$pfx" WINEDEBUG=-all WINEDLLOVERRIDES="mscoree,mshtml="
      "$WINE_A64/bin/wine" wineboot -u && "$WINE_A64/bin/wineserver" -w ) > "$tmp/wineboot.log" 2>&1 ||
        { cat "$tmp/wineboot.log"; exit 1; }
    touch "$pfx/.vnlab-a64"
fi

cp --remove-destination "$dll" "$pfx/drive_c/windows/system32/xtajit.dll"

# Box64PresetManager + WowBox64Env (numbers end with a dot) + addBox64EnvVars. The app keeps
# "Performance (TSO)" without barriers on builds before 0.4.5 (told apart by the file name here).
case "$given" in ""|*0.4.[0-4]*) tso=0 ;; *) tso=1 ;; esac
declare -A e
case "$preset" in
    tso|perf) e=([SAFEFLAGS]=1 [FASTNAN]=1 [FASTROUND]=1 [X87DOUBLE]=1 [BIGBLOCK]=3 [FORWARD]=512 [CALLRET]=0 [WAIT]=1)
              e[STRONGMEM]=$([ "$preset" = tso ] && echo $tso || echo 0) ;;
    compat) e=([SAFEFLAGS]=2 [FASTNAN]=0 [FASTROUND]=0 [X87DOUBLE]=1 [BIGBLOCK]=0 [STRONGMEM]=1 [FORWARD]=128 [CALLRET]=0 [WAIT]=1) ;;
    none) ;;
    *) echo "unknown preset $preset" >&2; exit 2 ;;
esac
envs=(BOX64_NOBANNER=$((1 - boxlog)). BOX64_DYNAREC=1. BOX64_X11GLX=1. BOX64_NORCFILES=1. BOX64_DYNAREC_ALIGNMENT=0.)
if [ "$preset" != none ]; then
    for k in "${!e[@]}"; do envs+=("BOX64_DYNAREC_$k=${e[$k]}."); done
    envs+=(BOX64_AVX=0. BOX64_MMAP32=1.)
fi
[ "$boxlog" = 1 ] && envs+=(BOX64_LOG=1.)
for v in "${box[@]}"; do
    [[ "${v#*=}" =~ ^-?[0-9]+$ ]] && v="$v."
    envs+=("$v")
done
args=(); for v in "${envs[@]}"; do args+=(--env "$v"); done

# A 32-bit program started by its Unix path crashes under qemu before it begins; a Z: path works.
if [ -f "$1" ]; then
    prog="$(readlink -f "$1")"; shift
    set -- "Z:${prog//\//\\}" "$@"
    pass=(--cwd "$(dirname "$prog")" "${pass[@]}")
fi
echo "dll: $(sha256sum "$dll" | cut -c1-16) preset: $preset"
"$lab/run.sh" --wine "$WINE_A64" --prefix "$prefix" --locale ja "${args[@]}" "${pass[@]}" -- "$@"
