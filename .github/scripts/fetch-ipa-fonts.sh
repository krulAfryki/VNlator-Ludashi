#!/usr/bin/env bash
# Bundles the IPA fonts (IPA Font License v1.0) as plain assets in assets/fonts/ipa/ (the APK deflates
# them; a tar.xz needed unpacking on the phone, which failed silently in build 44).
# They are metric-compatible with MS Gothic / MS PGothic / MS Mincho / MS PMincho (1 em line height,
# half-width Latin), unlike Noto CJK (~1.45 em, full-width average), which made text tiny and widely
# spaced in engines that size fonts by cell height (Subarashiki Hibi). WineFontManager maps the
# MS names onto them. The font files have not changed since 2011; every file is SHA-256 pinned.
set -euo pipefail
mkdir -p "${1:?assets dir}"
out_dir="$(cd "$1" && pwd)/fonts"   # absolute: the script cd's into a temp dir below
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cd "$work"
apt-get download fonts-ipafont-gothic fonts-ipafont-mincho >/dev/null 2>&1 || {
  sudo apt-get update -qq >/dev/null
  apt-get download fonts-ipafont-gothic fonts-ipafont-mincho
}
mkdir -p x ipafont
for deb in *.deb; do dpkg-deb -x "$deb" x; done
cp x/usr/share/fonts/opentype/ipafont-gothic/ipag.ttf x/usr/share/fonts/opentype/ipafont-gothic/ipagp.ttf \
   x/usr/share/fonts/opentype/ipafont-mincho/ipam.ttf x/usr/share/fonts/opentype/ipafont-mincho/ipamp.ttf ipafont/
cp x/usr/share/doc/fonts-ipafont-gothic/copyright ipafont/IPA_Font_License.txt
(cd ipafont && sha256sum -c - <<'SUMS'
503af4a8b84d1079b8e2e358dc7f7a7fb8cb7a1f212f35eaef6782dbfc75a55e  ipag.ttf
a63f6153841e56ec9df1b31a54d98d3f41d8aaa1c3d8df30a33502296f5b8068  ipagp.ttf
ab923870b9ea047179c14fa78eede8d3957b6bfed26577253b5f08f75c102a34  ipam.ttf
75c2fd0b6f3f2b2c56a95b7ac2236034a04e0b83605ffb6d149b6dcbbcfb06fb  ipamp.ttf
SUMS
)
rm -rf "$out_dir/ipa" "$out_dir/ipafont.txz"
mkdir -p "$out_dir/ipa"
cp ipafont/* "$out_dir/ipa/"
ls -la "$out_dir/ipa"
