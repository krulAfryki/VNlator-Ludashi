#!/usr/bin/env bash
# run.sh on the app's own X server (app/src/main/cpp/ludashix11, "X++") instead of Xvfb.
#   xpp.sh [run.sh options...] <program.exe> [args...]      same options and input script
#   xpp.sh --probe [run.sh options...] [-- test-id prefixes...]        VNprobe on X++
# Screenshots are what the app's renderer would show (windows composed in scene order, cursor,
# fit-window crop); the server's log is results/run/xpp.log. Extra options:
#   --egl        keep Wine's EGL (default: GLX, the app sets WINE_X11FORCEGLX)
#   --no-shm     no shared memory: window surfaces go through PutImage
#   --all-ext    let Wine use XRandR/XComposite (hidden by default; XRender is off by registry)
#   --fit MODE   fit game window: 0 off, 1 on, 2 small full-screen modes (the app's default)
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/lib.sh"

glx=1; shm=1; hide=1; fit=2; probe=0; wine=""; prefix=""; desktop=1280x720; pass=()
while [ $# -gt 0 ]; do
    case "$1" in
        --egl) glx=0 ;;
        --no-shm) shm=0 ;;
        --all-ext) hide=0 ;;
        --fit) fit="$2"; shift ;;
        --probe) probe=1 ;;
        --wine) wine="$2"; pass+=("$1" "$2"); shift ;;
        --prefix) prefix="$2"; pass+=("$1" "$2"); shift ;;
        --desktop) desktop="$2"; pass+=("$1" "$2"); shift ;;
        *) pass+=("$1") ;;
    esac
    shift
done
[ "${#pass[@]}" -gt 0 ] || [ "$probe" = 1 ] || { sed -n '2,11p' "$0"; exit 2; }
if [ -z "$prefix" ]; then
    prefix=$([ "$probe" = 1 ] && echo xpp-probe || echo xpp)
    pass=(--prefix "$prefix" "${pass[@]}")
fi

work="$(mktemp -d "${TMPDIR:-/tmp}/xpp.XXXXXX")"
trap 'rm -rf "$work"' EXIT
build="${XPP_BUILD:-$VNLAB_TMP/xpp-build}"
mkdir -p "$work/tools" "$work/bin" "$work/stubs" "$build"
if [ -z "${XPP_HOST:-}" ]; then
    (
        flock 7
        [ -f "$build/Makefile" ] || cmake -S "$VNLAB_REPO/app/src/main/cpp/ludashix11" -B "$build" \
            -DCMAKE_BUILD_TYPE=RelWithDebInfo > "$build/configure.log" 2>&1
        nice cmake --build "$build" -j2 --target ludashix11_host > "$build/build.log" 2>&1
    ) 7>"$build/.lock" || { grep -m10 error "$build/build.log"; exit 1; }
    XPP_HOST="$build/ludashix11_host"
fi
gcc -shared -fPIC -O1 -o "$work/xpp_shm.so" "$here/xpp/shm.c" -lpthread || exit 1
# Not used on the phone: empty libraries make the lab's winex11 turn these off.
if [ "$hide" = 1 ]; then
    for lib in libXcomposite.so.1 libXrandr.so.2; do
        gcc -shared -fPIC -o "$work/stubs/$lib" -x c /dev/null || exit 1
    done
fi
printf '#!/bin/sh\nexec python3 "%s" xdotool "$@"\n' "$here/xpp/server.py" > "$work/bin/xdotool"
printf '#!/bin/sh\nexec python3 "%s" import "$@"\n' "$here/xpp/server.py" > "$work/bin/import"
chmod +x "$work/bin/"*

# A copy of the lab scripts whose "X server" is X++: run.sh and vnprobe.sh stay as they are.
cp "$here/run.sh" "$here/vnprobe.sh" "$here/screencheck.py" "$work/tools/"
ln -s "$here/prefix.sh" "$work/tools/prefix.sh"
{
    cat "$here/lib.sh"
    cat <<LIB
VNLAB_REPO="$VNLAB_REPO"
vnlab_start_x() {
    local dir="\$1" i
    rm -f "\$dir/display" "\$dir/ctrl" "\$dir/shm"
    LUDASHI_HOST_FIT=$fit LUDASHI_HOST_SIZE=$desktop python3 "$here/xpp/server.py" serve --host "$XPP_HOST" --dir "\$dir" 2>"\$dir/xpp-server.log" &
    VNLAB_XVFB_PID=\$!
    for i in \$(seq 200); do [ -s "\$dir/display" ] && break; sleep 0.1; done
    [ -s "\$dir/display" ] || { echo "X++ did not start (see \$dir/xpp-server.log)" >&2; return 1; }
    export DISPLAY=":\$(cat "\$dir/display")" XPP_CTRL="\$dir/ctrl" XPP_SHM="\$dir/shm"
    export PATH="$work/bin:\$PATH"
    [ $shm = 1 ] && export LD_PRELOAD="$work/xpp_shm.so\${LD_PRELOAD:+:\$LD_PRELOAD}"
    export LD_LIBRARY_PATH="$work/stubs\${LD_LIBRARY_PATH:+:\$LD_LIBRARY_PATH}"
}
LIB
} > "$work/tools/lib.sh"

# The prefix's X11 driver settings as the app writes them for X++.
w="$(vnlab_wine_dir "$wine")"
pfx="$VNLAB_TMP/prefixes/$prefix"
[ -f "$pfx/.vnlab-prefix" ] || "$here/prefix.sh" "$prefix" --wine "$w" --desktop "$desktop" || exit 1
(
    vnlab_wine_env "$pfx" "$w"
    unset DISPLAY
    key='HKCU\Software\Wine\X11 Driver'
    WINEDEBUG=-all wine reg add "$key" /v ClientSideWithRender /d N /f
    if [ "$glx" = 1 ]; then WINEDEBUG=-all wine reg add "$key" /v UseEGL /d N /f
    else WINEDEBUG=-all wine reg delete "$key" /v UseEGL /f; fi
    wineserver -w
) > /dev/null 2>&1

if [ "$probe" = 1 ]; then
    bash "$work/tools/vnprobe.sh" "${pass[@]}"
else
    bash "$work/tools/run.sh" "${pass[@]}"
fi
