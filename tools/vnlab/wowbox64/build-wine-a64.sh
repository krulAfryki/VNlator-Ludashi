#!/usr/bin/env bash
# Builds an ARM64 Wine 11.9 that can show windows, for game.sh (README.md): the unix side for
# aarch64 Linux and the aarch64 PE files. The i386 PE files are the lab's patched ones.
# Nothing is installed on the host: arm64 libraries are unpacked into <work>/root.
#
#   build-wine-a64.sh <work dir>          (about 40 min on 3 cores, needs about 4 GB)
# Result: <work>/wine (an installed layout). <work>/build can be deleted afterwards.
# Needs: VN lab set up (/opt/vnlab), aarch64-linux-gnu-gcc, i686-w64-mingw32-gcc, git,
# LLVM_MINGW = llvm-mingw directory (the one build-wowbox64.sh downloads),
# WINE_SRC = a git clone holding the wine-11.9 tag (default: cloned from GitHub).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$here/../../.."
W="$(mkdir -p "${1:?work dir}" && cd "$1" && pwd)"
LLVM_MINGW="${LLVM_MINGW:?llvm-mingw directory}"
JOBS="${JOBS:-3}"
R="$W/root"; L="$R/usr/lib/aarch64-linux-gnu"

# arm64 packages from Ubuntu, with a private apt state (the host's packages are not touched).
if [ ! -f "$W/.root-ok" ]; then
    mkdir -p "$W/apt/state" "$W/apt/cache/archives/partial" "$R"
    touch "$W/apt/state/status"
    for s in noble noble-updates; do
        echo "deb [signed-by=/usr/share/keyrings/ubuntu-archive-keyring.gpg] http://ports.ubuntu.com/ubuntu-ports $s main universe"
    done > "$W/apt/sources.list"
    cat > "$W/apt/apt.conf" <<CONF
APT::Architecture "arm64";
APT::Architectures "arm64";
Dir::State "$W/apt/state";
Dir::State::status "$W/apt/state/status";
Dir::Cache "$W/apt/cache";
Dir::Etc::sourcelist "$W/apt/sources.list";
Dir::Etc::sourceparts "-";
Dir::Etc::preferencesparts "-";
Debug::NoLocking "1";
APT::Sandbox::User "root";
CONF
    APT_CONFIG="$W/apt/apt.conf" apt-get update -q
    APT_CONFIG="$W/apt/apt.conf" apt-get install -y -q --download-only --no-install-recommends \
        libx11-dev libxext-dev libxrandr-dev libxrender-dev libxcursor-dev libxi-dev libxfixes-dev \
        libxinerama-dev libxcomposite-dev libxkbfile-dev libxkbregistry-dev libxxf86vm-dev \
        libfreetype-dev libfontconfig-dev libpulse-dev libgl-dev libegl-dev libgl1-mesa-dri libglx-mesa0
    for d in "$W"/apt/cache/archives/*.deb; do dpkg-deb -x "$d" "$R"; done
    # The C library comes from the cross toolchain; these copies would be picked up instead.
    for f in /usr/aarch64-linux-gnu/lib/*; do n="$(basename "$f")"; rm -f "${L:?}/${n:?}" 2>/dev/null || true; done
    rm -rf "$W/apt"
    touch "$W/.root-ok"
fi

src="$W/src"
if [ ! -d "$src/.git" ]; then
    if [ -n "${WINE_SRC:-}" ]; then
        git clone -q --shared --no-checkout "$WINE_SRC" "$src"
        git -C "$src" checkout -q "$(git -C "$src" log --all --format=%H --grep='^Release 11.9\.$' | head -1)"
    else
        git clone -q --depth 1 --branch wine-11.9 https://github.com/wine-mirror/wine "$src"
    fi
    git -C "$src" apply "$here/qemu-write-fault.patch"
fi

export PATH="$LLVM_MINGW/bin:$PATH"
if [ ! -x "$W/tools/tools/winebuild/winebuild" ]; then
    mkdir -p "$W/tools"
    (cd "$W/tools" && "$src/configure" --enable-win64 --without-x --without-freetype > configure.log 2>&1 \
        && nice make -j"$JOBS" __tooldeps__ > make.log 2>&1)
fi

mkdir -p "$W/build"
if [ ! -f "$W/build/Makefile" ]; then
    (cd "$W/build" && \
     PKG_CONFIG=/usr/bin/pkg-config PKG_CONFIG_LIBDIR="$L/pkgconfig:$R/usr/share/pkgconfig" PKG_CONFIG_SYSROOT_DIR="$R" \
     "$src/configure" --host=aarch64-linux-gnu --with-wine-tools="$W/tools" --enable-archs=aarch64,i386 \
        --disable-tests --disable-winemenubuilder \
        CC="${CC_A64:-aarch64-linux-gnu-gcc}" i386_CC=i686-w64-mingw32-gcc aarch64_CC=aarch64-w64-mingw32-clang \
        CFLAGS='-O2 -U_FORTIFY_SOURCE -D_FORTIFY_SOURCE=0' CROSSCFLAGS=-O2 \
        CPPFLAGS="-idirafter $R/usr/include -idirafter $R/usr/include/aarch64-linux-gnu" \
        LDFLAGS="-L$L -Wl,-rpath-link,$L -Wl,-rpath-link,$L/pulseaudio" \
        X_CFLAGS="-idirafter $R/usr/include" X_LIBS="-L$L" --x-includes="$R/usr/include" --x-libraries="$L" \
        --with-x --with-opengl --with-pulse --without-gstreamer --without-vulkan --without-alsa --without-dbus \
        --without-gnutls --without-cups --without-sane --without-krb5 --without-usb --without-pcap \
        --without-netapi --without-wayland --without-ffmpeg --without-oss --without-gettext --without-sdl \
        --without-udev --without-capi --without-gphoto --without-v4l2 --without-pcsclite > configure.log 2>&1) \
        || { tail -20 "$W/build/configure.log"; exit 1; }
    # include/rmxftmpl.h needs one more tool, which __tooldeps__ does not build.
    gcc -O2 -o "$W/make_xftmpl" "$src/tools/make_xftmpl.c" -I"$src/include" -I"$W/tools/include"
    sed -i "s|$W/tools/tools/make_xftmpl|$W/make_xftmpl|g" "$W/build/Makefile"
fi

# The aarch64 PE files and the unix libraries only; the i386 PE files come from the lab.
cd "$W/build"
targets="$(grep -oE '^[^ :#]*aarch64-windows/[^ :]*\.(dll|exe|drv|sys|cpl|ocx|acm|ax|tlb|ds|com|msstyles|vxd)\b' Makefile | sort -u)
$(grep -oE '^(dlls|programs)/[^ :]*\.so' Makefile | sort -u) loader/wine loader/wine-preloader server/wineserver"
# shellcheck disable=SC2086
nice make -j"$JOBS" -k $targets > make.log 2>&1 || { grep -m20 -E 'error:|\*\*\*' make.log; exit 1; }

# Installed layout.
VNLAB="${VNLAB:-/opt/vnlab}"
D="$W/wine"
mkdir -p "$D/bin" "$D/lib/wine/aarch64-unix" "$D/lib/wine/aarch64-windows" "$D/share"
cp dlls/*/*.so programs/*/*.so "$D/lib/wine/aarch64-unix/" 2>/dev/null || true
cp loader/wine loader/wine-preloader "$D/lib/wine/aarch64-unix/"
cp server/wineserver "$D/bin/wineserver"
for f in dlls/*/aarch64-windows/* programs/*/aarch64-windows/*; do
    case "$f" in *.a|*.o|*.res) ;; *) [ ! -f "$f" ] || cp "$f" "$D/lib/wine/aarch64-windows/" ;; esac
done
aarch64-linux-gnu-strip --strip-unneeded "$D/bin/wineserver" "$D/lib/wine/aarch64-unix/"*
for f in "$D/lib/wine/aarch64-windows/"*; do llvm-strip --strip-all "$f" 2>/dev/null || true; done
ln -sfn "$VNLAB/wine/lib/wine/i386-windows" "$D/lib/wine/i386-windows"
ln -sfn "$VNLAB/wine/share/wine" "$D/share/wine"
# bin/wine is a script, so the arm64 libraries are given to the arm64 processes only.
cat > "$D/bin/wine" <<SH
#!/bin/sh
export QEMU_LD_PREFIX=/usr/aarch64-linux-gnu
export LD_LIBRARY_PATH="$L:$L/pulseaudio\${LD_LIBRARY_PATH:+:\$LD_LIBRARY_PATH}"
export LIBGL_DRIVERS_PATH="$L/dri" __EGL_VENDOR_LIBRARY_DIRS="$R/usr/share/glvnd/egl_vendor.d"
exec "$D/lib/wine/aarch64-unix/wine" "\$@"
SH
printf '#!/bin/sh\nexec "%s/bin/wine" winepath.exe "$@"\n' "$D" > "$D/bin/winepath"
chmod +x "$D/bin/wine" "$D/bin/winepath"
echo "ARM64 Wine ready: $D"
