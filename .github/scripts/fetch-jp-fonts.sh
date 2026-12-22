#!/usr/bin/env bash
# Bundles the Ume fonts (free licence, shipped with them) as plain assets in <assets dir>/fonts/ume/
# (the APK deflates them). WineFontManager maps the MS Japanese font names onto them.
# Why Ume: its Latin and symbol widths and line height match MS Gothic, MS PGothic and MS UI Gothic
# (IPA only matched MS Gothic widths). Family names stay "Ume ..."; metrics are not touched. Two changes,
# both to behave like the Japanese MS fonts: U+005C is drawn as the yen sign, and the gasp table turns on
# grey smoothing above 20 px (Ume's own table keeps text 1-bit up to 24 px).
# The package and the fontTools wheel are SHA-256 pinned. Safe to run again: the output is rebuilt.
# Usage: fetch-jp-fonts.sh <assets dir>
set -euo pipefail

die() { echo "fetch-jp-fonts: $*" >&2; exit 1; }

[ $# = 1 ] || die "usage: fetch-jp-fonts.sh <assets dir>"
mkdir -p "$1/fonts"
fonts_dir="$(cd "$1/fonts" && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

deb_sha256=1b1ed2bef53ff395439ce3999b8c28dc8b9bff9d4d0de31cc440a1f331b4a9b9
# The Debian pool drops old versions; snapshot.debian.org (by SHA-1) keeps them.
deb_urls=(
    https://deb.debian.org/debian/pool/main/f/fonts-horai-umefont/fonts-horai-umefont_670-5_all.deb
    https://snapshot.debian.org/file/692b090d7bbfda08e6adb20433c530a8ce8efe52
)
wheel_sha256=241313683afd3baacb32a6bd124d0bce7404bc5280e12e291bae1b9bba28711d
wheel_urls=(
    https://files.pythonhosted.org/packages/d0/9c/df0ef2c51845a13043e5088f7bb988ca6cd5bb82d5d4203d6a158aa58cf2/fonttools-4.59.0-py3-none-any.whl
)

# fetch <file> <sha256> <url>...: the first URL that gives the pinned file.
fetch() {
    local out="$1" sum="$2" url
    shift 2
    for url in "$@"; do
        if curl -fsSL --retry 3 --retry-delay 5 --connect-timeout 30 --max-time 600 -o "$out" "$url" &&
            echo "$sum  $out" | sha256sum -c --status; then
            return 0
        fi
        echo "fetch-jp-fonts: no good file from $url" >&2
    done
    die "could not download $(basename "$out")"
}

fetch "$work/umefont.deb" "$deb_sha256" "${deb_urls[@]}"
# A pure Python wheel is importable as it is: no pip or venv needed.
wheel="$work/fonttools.whl"
fetch "$wheel" "$wheel_sha256" "${wheel_urls[@]}"

dpkg-deb -x "$work/umefont.deb" "$work/x"
mkdir "$work/ume"
cat > "$work/remap.py" <<'PY'
import sys
wheel, src, out = sys.argv[1:4]
sys.path.insert(0, wheel)
from fontTools.ttLib import TTFont
from fontTools.ttLib.tables._g_a_s_p import table__g_a_s_p

for name in ("ume-tgo4", "ume-pgo4", "ume-ugo4", "ume-tmo3", "ume-pmo3"):
    font = TTFont(f"{src}/{name}.ttf", recalcBBoxes=False, recalcTimestamp=False)
    changed = 0
    for table in font["cmap"].tables:
        if table.isUnicode() and 0x5C in table.cmap and 0xA5 in table.cmap:
            table.cmap[0x5C] = table.cmap[0xA5]
            changed += 1
    if not changed:
        sys.exit(f"{name}: no cmap table with U+005C and U+00A5")
    # Replaced, not edited: Ume's gasp table has trailing bytes fontTools cannot read.
    gasp = table__g_a_s_p()
    gasp.version = 1
    gasp.gaspRange = {9: 9, 20: 5, 0xFFFF: 11}
    font["gasp"] = gasp
    font.save(f"{out}/{name}.ttf")
    check = TTFont(f"{out}/{name}.ttf").getBestCmap()
    if check[0x5C] != check[0xA5]:
        sys.exit(f"{name}: U+005C was not remapped")
PY
python3 -I "$work/remap.py" "$wheel" "$work/x/usr/share/fonts/truetype/horai-umefont" "$work/ume" ||
    die "font conversion failed"
cp "$work/x/usr/share/doc/fonts-horai-umefont/copyright" "$work/ume/UmeFont_License.txt"

# Also removes what the earlier IPA script left in a reused checkout.
rm -rf "$fonts_dir/ume" "$fonts_dir/ipa" "$fonts_dir/ipafont.txz"
mv "$work/ume" "$fonts_dir/ume"
ls -l "$fonts_dir/ume"
