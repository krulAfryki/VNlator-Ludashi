#!/usr/bin/env bash
# Builds our patched i386 Wine PE DLLs (wine-patches/*) and overlays them onto the lab's Wine 11.9,
# the same way the phone overlays them (WinePatchOverlay). Incremental: the source tree and the i386
# build dir are kept, so after the first run only touched files recompile.
#
#   apply-patches.sh                 rebuild + overlay every module in build-wine-patches.sh MODULES
#   apply-patches.sh quartz qasf     only these modules (any Wine i386 PE module name works)
#   apply-patches.sh --restore [m..] put the original 11.9 DLLs back (all overlaid modules if none given)
#   apply-patches.sh --status        list overlaid modules and whether they differ from the original
#   --wine DIR                       overlay another install (e.g. a private copy, see --clone)
#   --clone NAME                     make /opt/vnlab/wine-NAME (hardlinked copy of the pristine lab
#                                    install) and overlay there; run games with run.sh --wine NAME
#   --patches DIR                    take *.patch from DIR/<dll>/ instead of the repo's wine-patches/
#   --no-overlay                     only build (DLLs land in $VNLAB/build/out)
#
# Patches are re-applied from scratch on every run (tree reset to wine-11.9, then git apply of every
# patch), so edits to a .patch file, new patches and removed patches are all picked up.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
. "$here/lib.sh"
repo="$VNLAB_REPO"
patches="$repo/wine-patches"
wine="$VNLAB/wine"
orig="$VNLAB/wine-orig/i386-windows"     # pristine 11.9 copies of every DLL we ever overlaid
bld="$VNLAB/build/i386"
out="$VNLAB/build/out"
mode=build; overlay=1; mods=()

while [ $# -gt 0 ]; do
    case "$1" in
        --restore) mode=restore ;;
        --status) mode=status ;;
        --wine) wine="$(vnlab_wine_dir "$2")"; shift ;;
        --clone) clone="$2"; shift ;;
        --patches) patches="$(cd "$2" && pwd)"; shift ;;
        --no-overlay) overlay=0 ;;
        -h|--help) sed -n '2,19p' "$0"; exit 0 ;;
        -*) echo "unknown option $1" >&2; exit 2 ;;
        *) mods+=("${1%.dll}") ;;
    esac
    shift
done

vnlab_lock

[ -n "${clone:-}" ] && wine="$(vnlab_make_clone "$clone")"
dlldir="$wine/lib/wine/i386-windows"
[ -d "$dlldir" ] || { echo "no Wine install at $wine (run setup.sh)" >&2; exit 1; }

if [ "$mode" = status ]; then
    for f in "$orig"/*.dll "$orig"/*.exe "$orig"/*.ocx "$orig"/*.acm; do
        [ -e "$f" ] || continue
        m=$(basename "$f")
        if cmp -s "$f" "$dlldir/$m"; then echo "$m: original"; else echo "$m: PATCHED ($(stat -c %y "$dlldir/$m" | cut -d. -f1))"; fi
    done
    exit 0
fi

if [ "$mode" = restore ]; then
    [ ${#mods[@]} -gt 0 ] || for f in "$orig"/*.dll "$orig"/*.exe "$orig"/*.ocx "$orig"/*.acm; do [ -e "$f" ] && mods+=("$(basename "$f" .dll)"); done
    for m in "${mods[@]}"; do
        f="$m.dll"; [[ "$m" != *.exe && "$m" != *.ocx && "$m" != *.acm ]] || f="$m"
        [ -f "$orig/$f" ] || { echo "$m: no backup, skipped"; continue; }
        cp --remove-destination "$orig/$f" "$dlldir/$f"
        echo "$f restored"
    done
    exit 0
fi

eval "$(grep -m1 '^SSE_MODULES=' "$repo/.github/scripts/build-wine-patches.sh")"
if [ ${#mods[@]} -eq 0 ]; then
    # Same module list CI ships to the phone.
    eval "$(grep -m1 '^MODULES=' "$repo/.github/scripts/build-wine-patches.sh")"
    mods=("${MODULES[@]}")
fi

t0=$(date +%s)
vnlab_prepare_src "$patches"
vnlab_configure "$bld" --disable-tests

mkdir -p "$out" "$orig"
for m in "${mods[@]}"; do
    case "$m" in # programs carry their extension
        *.exe) f="$m" target="programs/${m%.exe}/i386-windows/$m" ;;
        *.ocx|*.acm) f="$m" target="dlls/$m/i386-windows/$m" ;;
        *) f="$m.dll" target="dlls/$m/i386-windows/$m.dll" ;;
    esac
    flags=()
    [[ "${SSE_MODULES:-}" != *" $m "* ]] || flags=(i386_CFLAGS="-g -O2 -msse2 -mfpmath=sse")
    make -C "$bld" -j"$VNLAB_JOBS" "${flags[@]}" "$target" > "$bld/make-$m.log" 2>&1 \
        || { tail -30 "$bld/make-$m.log"; echo "build of $m failed (log $bld/make-$m.log)" >&2; exit 1; }
    i686-w64-mingw32-strip -o "$out/$f" "$bld/$target"
    grep -q "Wine builtin DLL" "$out/$f"
    if [ "$overlay" = 1 ]; then
        [ -f "$orig/$f" ] || cp "$VNLAB/wine/lib/wine/i386-windows/$f" "$orig/$f"
        if cmp -s "$out/$f" "$dlldir/$f"; then
            echo "$f built, unchanged in $dlldir"
        else
            cp --remove-destination "$out/$f" "$dlldir/$f"
            echo "$f built and overlaid onto $dlldir"
        fi
    else
        echo "$f built: $out/$f"
    fi
done
echo "Done in $(( $(date +%s) - t0 )) s. Running wineservers keep old DLLs loaded: restart the game."
