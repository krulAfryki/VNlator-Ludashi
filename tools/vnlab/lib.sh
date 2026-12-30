# Shared helpers for the VN lab scripts (sourced, not run).
VNLAB="${VNLAB:-/opt/vnlab}"
VNLAB_TMP="${VNLAB_VAR:-${VNLAB_TMP:-/opt/vnlab/var}}"   # prefixes, results, winetest (durable: /tmp gets wiped)
VNLAB_REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
VNLAB_SRC="$VNLAB/build/wine"
VNLAB_JOBS="${VNLAB_JOBS:-4}"
VNLAB_CONFIGURE_FLAGS=(--enable-archs=i386 --enable-winegstreamer
    --without-x --without-freetype --without-gstreamer --without-vulkan --without-alsa
    --without-pulse --without-dbus --without-gnutls --without-fontconfig --without-cups
    --without-sane --without-krb5 --without-usb --without-pcap --without-netapi
    --without-unwind --without-wayland --without-ffmpeg)

# Takes the lab-wide build lock (one build/overlay at a time; several agents share the machine).
vnlab_lock() {
    mkdir -p "$VNLAB/build"
    exec 9>"$VNLAB/build/.lock"
    flock 9
}

# wine-11.9 source with every patch in $1 (default: the repo's wine-patches/) applied.
# Re-applied from scratch each time: edited, added and removed patches are all picked up; only the
# files the patches touch get new mtimes, so builds stay incremental.
vnlab_prepare_src() {
    local patches="${1:-$VNLAB_REPO/wine-patches}" p
    if [ ! -d "$VNLAB_SRC/.git" ]; then
        echo "Cloning wine-11.9 (once)..."
        rm -rf "$VNLAB_SRC"
        git clone -q --depth 1 --branch wine-11.9 https://github.com/wine-mirror/wine "$VNLAB_SRC"
    fi
    git -C "$VNLAB_SRC" reset -q --hard
    git -C "$VNLAB_SRC" clean -q -fd
    shopt -s nullglob
    for p in "$patches"/*/*.patch; do
        echo "Applying ${p#$patches/}"
        git -C "$VNLAB_SRC" apply "$p"
    done
    shopt -u nullglob
}

# Configures build dir $1 (i386 PE only, same flags as CI's build-wine-patches.sh) unless done.
# Extra configure args follow (e.g. --disable-tests).
vnlab_configure() {
    local dir="$1"; shift
    [ -f "$dir/Makefile" ] && return 0
    echo "Configuring $dir (once, ~2 min)..."
    mkdir -p "$dir"
    (cd "$dir" && "$VNLAB_SRC/configure" "${VNLAB_CONFIGURE_FLAGS[@]}" "$@" > configure.log 2>&1) \
        || { tail -20 "$dir/configure.log"; return 1; }
}

# Resolves a --wine argument: "" → the shared install, NAME → $VNLAB/wine-NAME, or a path.
vnlab_wine_dir() {
    local w="${1:-}"
    if [ -z "$w" ]; then echo "$VNLAB/wine"
    elif [ -d "$w/bin" ]; then (cd "$w" && pwd)
    else echo "$VNLAB/wine-$w"; fi
}

# Exports the environment every lab Wine process uses. $1 = prefix dir, $2 = wine install dir.
# WINEARCH=wow64 makes 32-bit programs run in new-style WoW64 (i386 PE DLLs on the 64-bit unix side),
# which is how the phone's arm64ec runtime runs them; the i386 unix libs of the package stay unused.
vnlab_wine_env() {
    export WINEPREFIX="$1"
    export VNLAB_WINE="$2"
    export WINEARCH=wow64
    export WINELOADER="$2/bin/wine" WINESERVER="$2/bin/wineserver"
    export PATH="$2/bin:$PATH"
    export WINEDLLOVERRIDES="${WINEDLLOVERRIDES:-mscoree,mshtml=}"   # no Mono/Gecko install prompts
    # Same GStreamer settings as the app (GuestProgramLauncherComponent): no GL elements, no
    # jpegdec/pngdec (they abort under bionic; keep the decoder choice identical).
    export WINE_GST_NO_GL=1
    export GST_PLUGIN_FEATURE_RANK="ximagesink:3000,jpegdec:NONE,pngdec:NONE"
    export LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER="${GALLIUM_DRIVER:-llvmpipe}"
}

# Starts a private Xvfb (free display number picked by Xvfb itself). $1 = run dir, $2 = WxH.
# Sets DISPLAY and VNLAB_XVFB_PID.
vnlab_start_x() {
    local dir="$1" size="${2:-1280x720}" i
    rm -f "$dir/xvfb.display"
    Xvfb -displayfd 3 -screen 0 "${size}x24" -nolisten tcp -noreset 3>"$dir/xvfb.display" 2>"$dir/xvfb.log" &
    VNLAB_XVFB_PID=$!
    for i in $(seq 400); do [ -s "$dir/xvfb.display" ] && break; sleep 0.1; done
    [ -s "$dir/xvfb.display" ] || { echo "Xvfb did not start (see $dir/xvfb.log)" >&2; return 1; }
    export DISPLAY=":$(head -1 "$dir/xvfb.display")"
}

# Starts a private PulseAudio with a null sink (no sound card here; audio APIs must still work and be
# paced in real time, like on the phone). $1 = run dir. Sets PULSE_SERVER and VNLAB_PULSE_PID.
vnlab_start_pulse() {
    local dir="$1" i
    mkdir -p "$dir/pulse"; chmod 700 "$dir/pulse"
    HOME="$dir/pulse" XDG_RUNTIME_DIR="$dir/pulse" pulseaudio -n --daemonize=no --exit-idle-time=-1 \
        --use-pid-file=no --log-target=stderr --log-level=error \
        -L "module-null-sink sink_name=vnlab rate=48000 norewinds=1" \
        -L "module-native-protocol-unix auth-anonymous=1 socket=$dir/pulse/native" \
        2>"$dir/pulse.log" &
    VNLAB_PULSE_PID=$!
    for i in $(seq 50); do [ -S "$dir/pulse/native" ] && break; sleep 0.1; done
    [ -S "$dir/pulse/native" ] || { echo "pulseaudio did not start (see $dir/pulse.log)" >&2; return 1; }
    export PULSE_SERVER="unix:$dir/pulse/native"
}

# Fontconfig that sees no host fonts: Wine then finds only its own fonts and the prefix's
# windows/Fonts, like the phone (whose fonts all come from WineFontManager). run.sh --host-fonts skips it.
vnlab_isolate_fonts() {
    local f="$VNLAB_TMP/fontconfig-empty.conf"
    mkdir -p "$VNLAB_TMP"
    [ -f "$f" ] || printf '<?xml version="1.0"?>\n<!DOCTYPE fontconfig SYSTEM "fonts.dtd">\n<fontconfig><cachedir>%s/fc-cache</cachedir></fontconfig>\n' "$VNLAB_TMP" > "$f"
    export FONTCONFIG_FILE="$f"
}

# Kills every process of this prefix (wineserver -k) plus our Xvfb/pulse.
vnlab_cleanup() {
    [ -n "${WINEPREFIX:-}" ] && "${WINESERVER:-wineserver}" -k 2>/dev/null || true
    [ -n "${VNLAB_PULSE_PID:-}" ] && kill "$VNLAB_PULSE_PID" 2>/dev/null || true
    [ -n "${VNLAB_XVFB_PID:-}" ] && kill "$VNLAB_XVFB_PID" 2>/dev/null || true
    return 0
}

# Makes $VNLAB/wine-NAME: a hardlinked copy of the shared install with the original 11.9 DLLs put
# back (pristine). Overlays always replace files (cp --remove-destination), never write through a
# hardlink, so copies and the shared install never affect each other. Prints the path.
vnlab_make_clone() {
    local dir="$VNLAB/wine-$1" f
    if [ ! -d "$dir" ]; then
        cp -al "$VNLAB/wine" "$dir.tmp"
        for f in "$VNLAB/wine-orig/i386-windows/"*.dll; do
            [ -e "$f" ] && cp --remove-destination "$f" "$dir.tmp/lib/wine/i386-windows/"
        done
        mv "$dir.tmp" "$dir"
    fi
    echo "$dir"
}
