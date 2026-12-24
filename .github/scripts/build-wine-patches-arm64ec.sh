#!/usr/bin/env bash
# 64-bit counterpart of build-wine-patches.sh: the same modules and wine-patches/, built as ARM64X
# DLLs (ARM64 + ARM64EC) for lib/wine/aarch64-windows, where the bundled arm64ec runtime loads the
# DLLs of 64-bit x86 programs from. Run it after build-wine-patches.sh.
#
# Same compiler as the runtime (bylaws llvm-mingw, clang 21.1.0) and the same flags: an unpatched
# build reproduces the shipped DLLs function for function. The build is checked against that
# (check-arm64ec-dlls.py) before the patches are applied, and again afterwards.
#
# --update-reference  refresh wine-arm64ec-reference.json from the bundled runtime (after a new
#                     runtime or module).
set -euo pipefail

WINE_TAG="wine-11.9"
RUNTIME_ID="wine-11.9-arm64ec"
TOOLCHAIN="llvm-mingw-20250920-ucrt-ubuntu-22.04-x86_64"
TOOLCHAIN_URL="https://github.com/bylaws/llvm-mingw/releases/download/20250920/$TOOLCHAIN.tar.xz"
TOOLCHAIN_SHA256="8dd8c34fc051a50c2fae86015f35057f8aae93fe1e19b34537ef1269a8b4c772"

scripts="$(cd "$(dirname "$0")" && pwd)"
repo_root="$(cd "$scripts/../.." && pwd)"
work="${RUNNER_TEMP:-/tmp}/wine-patches-build-arm64ec"
out="$repo_root/app/src/main/assets/wine_patches/$RUNTIME_ID/lib/wine/aarch64-windows"
# The module list lives in the i386 script: both architectures always get the same files.
read -r -a MODULES <<< "$(sed -n 's/^MODULES=(\(.*\))$/\1/p' "$scripts/build-wine-patches.sh")"
for i in "${!MODULES[@]}"; do case "${MODULES[i]}" in *.exe) unset "MODULES[i]" ;; esac; done # programs: 32-bit only
[ "${#MODULES[@]}" -gt 0 ] || { echo "::error::MODULES not found in build-wine-patches.sh"; exit 1; }

# file MODULE: programs carry their extension in MODULES. path MODULE: where the build tree has it
# (and, without the leading directory, the runtime).
file() { case "$1" in *.exe|*.acm) echo "$1" ;; *) echo "$1.dll" ;; esac; }
path() {
    case "$1" in
        *.exe) echo "programs/${1%.exe}/aarch64-windows/$1" ;;
        *.acm) echo "dlls/$1/aarch64-windows/$1" ;;
        *) echo "dlls/$1/aarch64-windows/$1.dll" ;;
    esac
}

rm -rf "$work" && mkdir -p "$work/shipped" "$work/vanilla" "$work/patched"

# LLVM_MINGW=<unpacked toolchain> skips the download.
if [ -z "${LLVM_MINGW:-}" ]; then
    curl -fsSL --retry 3 --retry-delay 5 --max-time 600 -o "$work/toolchain.tar.xz" "$TOOLCHAIN_URL"
    echo "$TOOLCHAIN_SHA256  $work/toolchain.tar.xz" | sha256sum -c -
    tar -xJf "$work/toolchain.tar.xz" -C "$work" && rm "$work/toolchain.tar.xz"
    LLVM_MINGW="$work/$TOOLCHAIN"
fi
export PATH="$LLVM_MINGW/bin:$PATH"
export READOBJ="$LLVM_MINGW/bin/llvm-readobj"
command -v arm64ec-w64-mingw32-clang >/dev/null || { echo "::error::no arm64ec compiler in $LLVM_MINGW"; exit 1; }

if [ "${1:-}" = --update-reference ]; then
    url=$(sed -n 's/.*String wineURL = "\(.*\)"/\1/p' "$repo_root/app/build.gradle")
    sha=$(sed -n 's/.*String wineSHA256 = "\(.*\)"/\1/p' "$repo_root/app/build.gradle")
    curl -fsSL --retry 3 --max-time 900 -o "$work/runtime.wcp" "$url"
    echo "$sha  $work/runtime.wcp" | sha256sum -c -
    mkdir "$work/runtime"
    wanted=(); for module in "${MODULES[@]}"; do wanted+=("*lib/wine/aarch64-windows/$(file "$module")"); done
    tar -xJf "$work/runtime.wcp" -C "$work/runtime" --wildcards "${wanted[@]}"
    for module in "${MODULES[@]}"; do
        name=$(file "$module")
        llvm-strip --strip-all -o "$work/shipped/$name" "$(find "$work/runtime" -path "*/lib/wine/aarch64-windows/$name")"
    done
    python3 -I "$scripts/check-arm64ec-dlls.py" reference "$work/shipped"
    exit 0
fi

for attempt in 1 2 3; do
    rm -rf "$work/wine"
    timeout 600 git clone -q --depth 1 --branch "$WINE_TAG" https://github.com/wine-mirror/wine "$work/wine" && break
    [ "$attempt" = 3 ] && { echo "::error::wine clone failed"; exit 1; }
    echo "wine clone attempt $attempt failed, retrying"; sleep 15
done

mkdir -p "$work/build"
cd "$work/build"
# Relative source path: __FILE__ strings, and so the checked section sizes, do not depend on $work.
configure() {
    ../wine/configure --enable-archs=arm64ec,aarch64 --disable-tests --enable-winegstreamer \
        --without-x --without-freetype --without-gstreamer --without-vulkan --without-alsa \
        --without-pulse --without-dbus --without-gnutls --without-fontconfig --without-cups \
        --without-sane --without-krb5 --without-usb --without-pcap --without-netapi \
        --without-unwind --without-wayland --without-ffmpeg > configure.log
}
# build DIR: makes every module and puts the stripped files into DIR.
build() {
    local targets=() module
    for module in "${MODULES[@]}"; do targets+=("$(path "$module")"); done
    make -j"$(nproc)" "${targets[@]}" > make.log 2>&1 || { tail -40 make.log; return 1; }
    for module in "${MODULES[@]}"; do
        llvm-strip --strip-all -o "$1/$(file "$module")" "$(path "$module")"
    done
}

configure
build "$work/vanilla"
python3 -I "$scripts/check-arm64ec-dlls.py" check-vanilla "$work/vanilla"

# The unix libraries stay the runtime's own: a patch must not change the interface to them.
if grep -h '^+++ ' "$repo_root"/wine-patches/*/*.patch | grep -qE 'unixlib\.h'; then
    echo "::error::a patch changes a unixlib interface; the runtime's .so would not match"; exit 1
fi
for patch in "$repo_root"/wine-patches/*/*.patch; do
    echo "Applying $(basename "$patch")"
    git -C "$work/wine" apply "$patch"
done
# Patches add source files (Makefile.in), so the makefiles are generated again.
configure
build "$work/patched"
python3 -I "$scripts/check-arm64ec-dlls.py" check-patched "$work/patched"

mkdir -p "$out"
for module in "${MODULES[@]}"; do
    name=$(file "$module")
    cp "$work/patched/$name" "$out/$name"
    echo "Staged 64-bit $name ($(stat -c %s "$out/$name") bytes)"
done
