#!/usr/bin/env bash
# One-time (idempotent) host setup for the VN lab. Run as root on Ubuntu 24.04 (noble) x86_64.
#   tools/vnlab/setup.sh            everything
#   VNLAB_SKIP_TESTS=1 setup.sh     skip pre-building the conformance test tree
# Result:
#   /opt/vnlab/wine          WineHQ wine-devel 11.9 (extracted from the .debs, NOT installed system
#                            wide: the distro's /usr/bin/wine stays untouched)
#   /opt/vnlab/wine-orig     originals of the DLLs our patches replace
#   /opt/vnlab/build         wine-11.9 source (+ our patches), i386 PE build trees (patches, tests)
#   /opt/vnlab/vnprobe       VNprobe exe + test clips
#   /opt/vnlab/var           prefixes/, results/, winetest/ (all durable state; override VNLAB_VAR)
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/lib.sh"
WINE_VERSION=11.9
DEB_VERSION="${WINE_VERSION}~noble-1"
export DEBIAN_FRONTEND=noninteractive
apt_get() { apt-get -o DPkg::Lock::Timeout=900 "$@"; }

echo "== host packages"
dpkg --print-foreign-architectures | grep -qx i386 || { dpkg --add-architecture i386; apt_get update -q; }
pkgs=(
  # runtime of wine-devel-amd64 11.9 (its Depends + the Recommends that matter here)
  libasound2t64 libasound2-plugins libavcodec60 libavformat60 libavutil58 libglib2.0-0t64
  libgphoto2-6t64 libgstreamer1.0-0 libgstreamer-plugins-base1.0-0 libpcap0.8t64 libpcsclite1 libpulse0
  libsane1 libudev1 libusb-1.0-0 libwayland-client0 libwayland-egl1 libx11-6 libxext6 libxkbcommon0
  libxkbregistry0 ocl-icd-libopencl1 libncurses6 libcups2 libdbus-1-3 libfontconfig1 libfreetype6
  libglu1-mesa libgnutls30t64 libgssapi-krb5-2 libkrb5-3 libodbc2 libsdl2-2.0-0 libv4l-0 libxcomposite1
  libxcursor1 libxfixes3 libxi6 libxinerama1 libxrandr2 libxrender1 libxxf86vm1 libgl1 libgl1-mesa-dri
  libegl1 libvulkan1 mesa-vulkan-drivers
  # GStreamer (winegstreamer.so is x86_64; 32-bit programs run in WoW64, so no i386 GStreamer needed)
  gstreamer1.0-plugins-base gstreamer1.0-plugins-good gstreamer1.0-plugins-bad gstreamer1.0-plugins-ugly
  gstreamer1.0-libav
  # display, input, audio, screenshots
  xvfb xdotool x11-utils imagemagick pulseaudio pulseaudio-utils python3-pil python3-numpy
  # fonts the app maps the Japanese/MS faces to
  fonts-ipafont fonts-ipaexfont fonts-noto-cjk
  # locales for --locale ja
  locales
  # patch/test/VNprobe builds
  curl gnupg git gcc-mingw-w64-i686 g++-mingw-w64-i686 g++-mingw-w64-x86-64 flex bison make gcc ffmpeg
  # installer extraction
  innoextract p7zip-full 7zip unshield cabextract msitools unzip
)
missing=()
for p in "${pkgs[@]}"; do dpkg-query -W -f='${Status}' "$p" 2>/dev/null | grep -q 'install ok installed' || missing+=("$p"); done
if [ ${#missing[@]} -gt 0 ]; then
    apt_get update -q || true
    apt_get install -y --no-install-recommends "${missing[@]}"
fi
for l in ja_JP.UTF-8 en_US.UTF-8; do
    grep -q "^$l UTF-8" /etc/locale.gen || echo "$l UTF-8" >> /etc/locale.gen
done
locale -a | grep -qi '^ja_JP.utf8$' && locale -a | grep -qi '^en_US.utf8$' || locale-gen > /dev/null

echo "== Wine $WINE_VERSION"
if [ "$("$VNLAB/wine/bin/wine" --version 2>/dev/null)" != "wine-$WINE_VERSION" ]; then
    mkdir -p "$VNLAB/dl"
    # Downloaded straight from the WineHQ pool (no apt source added to the system, nothing installed
    # system wide: the distro Wine stays as it is), verified like apt does: signed InRelease →
    # SHA-256 of Packages.gz → SHA-256 of each .deb.
    "$here/fetch-winehq.sh" "$DEB_VERSION" "$VNLAB/dl"
    x="$VNLAB/dl/x"; rm -rf "$x"; mkdir -p "$x"
    for d in "$VNLAB/dl"/wine-devel*_"${WINE_VERSION}"~noble-1_*.deb; do dpkg-deb -x "$d" "$x"; done
    rm -rf "$VNLAB/wine" "$VNLAB/wine-orig" "$VNLAB"/wine-vanilla
    mv "$x/opt/wine-devel" "$VNLAB/wine"; rm -rf "$x"
fi
"$VNLAB/wine/bin/wine" --version

echo "== our patched DLLs"
"$here/apply-patches.sh"

if [ "${VNLAB_SKIP_TESTS:-0}" != 1 ]; then
    echo "== conformance test tree (configure only; winetest.sh builds tests on demand)"
    (vnlab_lock; vnlab_configure "$VNLAB/build/i386-tests")
fi

echo "== VNprobe"
[ -f "$VNLAB/vnprobe/vnprobe.exe" ] && [ -f "$VNLAB/vnprobe/media/.complete" ] \
    || bash "$VNLAB_REPO/tools/vnprobe/build.sh" "$VNLAB/vnprobe"

echo "== default prefix"
"$here/prefix.sh" default
echo "VN lab ready. See tools/vnlab/README.md."
