#!/usr/bin/env bash
# Creates a lab WINEPREFIX configured like a VNnlator container:
#   prefix.sh <name> [--plain] [--force] [--wine NAME|DIR]
# → $VNLAB_TMP/prefixes/<name> (default /opt/vnlab/var/prefixes/<name>)
#   * 64-bit prefix run in WoW64 mode (WINEARCH=wow64), every DLL builtin (no overrides, like the phone).
#   * Japanese fonts copied into C:\windows\Fonts and HKCU\Software\Wine\Fonts\Replacements for the
#     MS/Japanese face names, exactly as WineFontManager.kt writes them (IPA fonts for MS Gothic/Mincho
#     and their full-width/half-width Japanese names, Noto CJK for Meiryo/Yu/Chinese/Korean faces);
#     grayscale font smoothing.
#   * Audio driver pulse (run.sh starts a private PulseAudio with a null sink).
#   * Virtual desktop 1280x720 (Explorer\Desktops) — run.sh also starts programs inside
#     `explorer /desktop=shell,<size>` like the app does.
#   * No crash dialog (HKCU\Software\Wine\WineDbg ShowCrashDialog=0): backtraces go to the log.
#   --plain: none of the VN settings (stock prefix, for Wine's conformance tests).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/lib.sh"

name=""; plain=0; force=0; winearg=""; desktop=1280x720
while [ $# -gt 0 ]; do
    case "$1" in
        --plain) plain=1 ;;
        --force) force=1 ;;
        --wine) winearg="$2"; shift ;;
        --desktop) desktop="$2"; shift ;;
        -h|--help) sed -n '2,15p' "$0"; exit 0 ;;
        -*) echo "unknown option $1" >&2; exit 2 ;;
        *) name="$1" ;;
    esac
    shift
done
[ -n "$name" ] || { sed -n '2,3p' "$0"; exit 2; }
pfx="$VNLAB_TMP/prefixes/$name"
wine="$(vnlab_wine_dir "$winearg")"
[ -x "$wine/bin/wine" ] || { echo "no Wine at $wine (run setup.sh)" >&2; exit 1; }

if [ -d "$pfx" ] && [ "$force" = 1 ]; then
    WINEPREFIX="$pfx" "$wine/bin/wineserver" -k 2>/dev/null || true
    rm -rf "$pfx"
fi
if [ -f "$pfx/.vnlab-prefix" ]; then echo "$pfx exists (use --force to recreate)"; exit 0; fi

mkdir -p "$pfx"
tmp="$(mktemp -d "$VNLAB_TMP/prefix-init.XXXXXX")"
vnlab_wine_env "$pfx" "$wine"
export WINEDEBUG=-all
trap 'vnlab_cleanup; rm -rf "$tmp"' EXIT
vnlab_start_x "$tmp" "$desktop"
t0=$(date +%s)
wine wineboot -i > "$tmp/wineboot.log" 2>&1 || { cat "$tmp/wineboot.log"; exit 1; }
wineserver -w

if [ "$plain" = 0 ]; then
    fonts="$pfx/drive_c/windows/Fonts"
    mkdir -p "$fonts"
    for f in /usr/share/fonts/opentype/ipafont-gothic/ipag.ttf /usr/share/fonts/opentype/ipafont-gothic/ipagp.ttf \
             /usr/share/fonts/opentype/ipafont-mincho/ipam.ttf /usr/share/fonts/opentype/ipafont-mincho/ipamp.ttf \
             /usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc /usr/share/fonts/opentype/noto/NotoSerifCJK-Regular.ttc; do
        [ -f "$f" ] && cp "$f" "$fonts/" || echo "warning: $f missing (run setup.sh)"
    done
    # Mirror of WineFontManager.kt (MS_GOTHIC, MS_PGOTHIC, MS_MINCHO, MS_PMINCHO, SANS_/SERIF_REPLACES).
    python3 -I - "$tmp/vn.reg" "$desktop" <<'PY'
import sys
out, desktop = sys.argv[1], sys.argv[2]
ipa = {
    "IPAGothic":  ["MS Gothic", "\uFF2D\uFF33 \u30B4\u30B7\u30C3\u30AF", "MS \u30B4\u30B7\u30C3\u30AF"],
    "IPAPGothic": ["MS PGothic", "\uFF2D\uFF33 \uFF30\u30B4\u30B7\u30C3\u30AF", "MS P\u30B4\u30B7\u30C3\u30AF", "MS UI Gothic"],
    "IPAMincho":  ["MS Mincho", "\uFF2D\uFF33 \u660E\u671D", "MS \u660E\u671D"],
    "IPAPMincho": ["MS PMincho", "\uFF2D\uFF33 \uFF30\u660E\u671D", "MS P\u660E\u671D"],
}
sans = ["Meiryo", "\u30E1\u30A4\u30EA\u30AA", "Meiryo UI", "Yu Gothic", "\u6E38\u30B4\u30B7\u30C3\u30AF", "Yu Gothic UI",
        "SimHei", "Microsoft YaHei", "Microsoft JhengHei", "Malgun Gothic", "Gulim", "Dotum"]
serif = ["Yu Mincho", "\u6E38\u660E\u671D", "SimSun", "NSimSun", "MingLiU", "PMingLiU", "Batang"]
m = {}
for fam, names in ipa.items():
    for n in names: m[n] = fam
for n in sans: m[n] = "Noto Sans CJK JP"
for n in serif: m[n] = "Noto Serif CJK JP"
q = lambda s: '"' + s.replace('\\', '\\\\').replace('"', '\\"') + '"'
lines = ["Windows Registry Editor Version 5.00", "",
         "[HKEY_CURRENT_USER\\Software\\Wine\\Fonts\\Replacements]"]
lines += [f"{q(k)}={q(v)}" for k, v in m.items()]
lines += ["", "[HKEY_CURRENT_USER\\Control Panel\\Desktop]", '"FontSmoothing"="2"',
          '"FontSmoothingType"=dword:00000001', '"FontSmoothingGamma"=dword:00000578',
          '"FontSmoothingOrientation"=dword:00000001',
          "", "[HKEY_CURRENT_USER\\Software\\Wine\\Drivers]", '"Audio"="pulse"',
          "", "[HKEY_CURRENT_USER\\Software\\Wine\\Explorer]", '"Desktop"="shell"',
          "", "[HKEY_CURRENT_USER\\Software\\Wine\\Explorer\\Desktops]", f'"shell"="{desktop}"', ""]
open(out, "w", encoding="utf-16").write("\r\n".join(lines))
PY
    wine regedit /S "$(winepath -w "$tmp/vn.reg")" >> "$tmp/wineboot.log" 2>&1
    wineserver -w
    if ! grep -q 'IPAGothic' "$pfx/user.reg"; then echo "registry import failed" >&2; exit 1; fi
else
    WINEDEBUG=-all wine reg add 'HKCU\Software\Wine\Drivers' /v Audio /d pulse /f > /dev/null 2>&1
    wineserver -w
fi
# Crashes: no winedbg dialog waiting for a click; the backtrace goes to the log instead.
WINEDEBUG=-all wine reg add 'HKCU\Software\Wine\WineDbg' /v ShowCrashDialog /t REG_DWORD /d 0 /f > /dev/null 2>&1
wineserver -w
echo "plain=$plain wine=$wine desktop=$desktop created=$(date -Is)" > "$pfx/.vnlab-prefix"
echo "Prefix ready: $pfx ($(( $(date +%s) - t0 )) s)"
