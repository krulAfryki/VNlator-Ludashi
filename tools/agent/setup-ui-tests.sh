#!/data/data/com.termux/files/usr/bin/bash
# One-time local setup for running VNlator Robolectric UI screenshot tests on this phone.
# Installs: Termux aapt2 + JDK17 (for host tests), a Debian proot with JDK 21,
# Android SDK platform-35/build-tools-35, and a stub NDK (native builds are not needed for unit tests).
# Safe to re-run: existing pieces are skipped.
set -euo pipefail

SDK="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
TMP="${TMPDIR:-$PREFIX/tmp}"

echo "== Termux packages"
pkg install -y proot-distro openjdk-17 aapt2 unzip zip >/dev/null

echo "== Debian container (JDK 21)"
if ! proot-distro login debian -- bash -c 'true' >/dev/null 2>&1; then
  echo "Installing Debian proot (one time, ~50 MB)..."
  proot-distro install debian
fi
proot-distro login debian -- bash -c '
  set -e
  if ! command -v javac >/dev/null 2>&1; then
    export DEBIAN_FRONTEND=noninteractive
    apt-get update -qq
    apt-get install -y --no-install-recommends openjdk-21-jdk-headless unzip zip ca-certificates >/dev/null
  fi
  echo "Debian java: $(java -version 2>&1 | head -1)"
'

if [ ! -f "$SDK/platforms/android-35/android.jar" ]; then
  echo "== Downloading Android SDK platform 35"
  d="$(mktemp -d "$TMP/vnlator-sdk.XXXXXX")"
  trap 'rm -rf "$d"' EXIT
  curl -fsSL --retry 3 -o "$d/platform-35.zip" https://dl.google.com/android/repository/platform-35_r02.zip
  mkdir -p "$SDK/platforms/android-35"
  unzip -q "$d/platform-35.zip" -d "$SDK/platforms/android-35"
  if [ -d "$SDK/platforms/android-35/android-35" ]; then
    mv "$SDK/platforms/android-35/android-35"/* "$SDK/platforms/android-35/"
    rmdir "$SDK/platforms/android-35/android-35"
  fi
  rm -rf "$d"; trap - EXIT
fi

if [ ! -f "$SDK/build-tools/35.0.0/source.properties" ]; then
  echo "== Downloading Android SDK build-tools 35"
  d="$(mktemp -d "$TMP/vnlator-sdk.XXXXXX")"
  trap 'rm -rf "$d"' EXIT
  curl -fsSL --retry 3 -o "$d/build-tools-35.zip" https://dl.google.com/android/repository/build-tools_r35_linux.zip
  mkdir -p "$SDK/build-tools/35.0.0"
  unzip -q "$d/build-tools-35.zip" -d "$SDK/build-tools/35.0.0"
  if [ -d "$SDK/build-tools/35.0.0/android-15" ]; then
    mv "$SDK/build-tools/35.0.0/android-15"/* "$SDK/build-tools/35.0.0/"
    rmdir "$SDK/build-tools/35.0.0/android-15"
  fi
  rm -rf "$d"; trap - EXIT
fi

# AGP needs aapt2; x86_64 build-tools binary cannot run here. Use Termux's aarch64 aapt2
# (it runs both in Termux and inside the glibc proot Debian).
if [ ! -L "$SDK/build-tools/35.0.0/aapt2" ] || [ "$(readlink "$SDK/build-tools/35.0.0/aapt2" 2>/dev/null || true)" != "$PREFIX/bin/aapt2" ]; then
  rm -f "$SDK/build-tools/35.0.0/aapt2"
  ln -s "$PREFIX/bin/aapt2" "$SDK/build-tools/35.0.0/aapt2"
fi

# Unit tests do not build native code, but AGP configure/preBuild expects the pinned NDK directory.
NDK="$SDK/ndk/29.0.14206865"
if [ ! -f "$NDK/source.properties" ]; then
  mkdir -p "$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android"
  printf 'Pkg.Desc = Android NDK\nPkg.Revision = 29.0.14206865\n' > "$NDK/source.properties"
  : > "$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"
fi

echo "== UI test dependencies ready"
echo "SDK: $SDK"
echo "Run: bash tools/agent/ui-shots.sh --label test"
