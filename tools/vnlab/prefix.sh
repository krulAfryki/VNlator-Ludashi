#!/usr/bin/env bash
# Creates a lab WINEPREFIX configured like a VNnlator container:
#   prefix.sh <name> [--plain] [--force] [--wine NAME|DIR]
# → $VNLAB_TMP/prefixes/<name> (default /opt/vnlab/var/prefixes/<name>)
#   * 64-bit prefix run in WoW64 mode (WINEARCH=wow64), every DLL builtin (no overrides, like the phone).
#   * Japanese fonts copied into C:\windows\Fonts and HKCU\Software\Wine\Fonts\Replacements for the
#     MS/Japanese face names, exactly as WineFontManager.kt writes them (Ume fonts for MS Gothic/Mincho
#     and their full-width/half-width Japanese names, built by .github/scripts/fetch-jp-fonts.sh like
#     the APK's; Noto CJK for Meiryo/Yu/Chinese/Korean faces); grayscale font smoothing.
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
# Keep the host's fonts out of the prefix (the phone has only Wine's and ours); wineboot would record them.
[ "$plain" = 1 ] || vnlab_isolate_fonts
export WINEDEBUG=-all
trap 'vnlab_cleanup; rm -rf "$tmp"' EXIT
vnlab_start_x "$tmp" "$desktop"
t0=$(date +%s)
wine wineboot -i > "$tmp/wineboot.log" 2>&1 || { cat "$tmp/wineboot.log"; exit 1; }
wineserver -w

if [ "$plain" = 0 ]; then
    fonts="$pfx/drive_c/windows/Fonts"
    mkdir -p "$fonts"
    ume="$VNLAB_TMP/jp-assets/fonts/ume"
    [ -f "$ume/ume-pmo3.ttf" ] || bash "$VNLAB_REPO/.github/scripts/fetch-jp-fonts.sh" "$VNLAB_TMP/jp-assets" > "$tmp/fonts.log" 2>&1 ||
        { cat "$tmp/fonts.log"; echo "could not get the Ume fonts" >&2; exit 1; }
    for f in "$ume"/*.ttf /usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc /usr/share/fonts/opentype/noto/NotoSerifCJK-Regular.ttc; do
        [ -f "$f" ] && cp "$f" "$fonts/" || echo "warning: $f missing (run setup.sh)"
    done
    # Mirror of WineFontManager.kt (MS_*, IPA_REPLACEMENTS, FALLBACKS, SANS_/SERIF_REPLACES).
    python3 -I - "$tmp/vn.reg" "$desktop" <<'PY'
import sys
out, desktop = sys.argv[1], sys.argv[2]
ume = {
    "Ume Gothic":    ["MS Gothic", "\uFF2D\uFF33 \u30B4\u30B7\u30C3\u30AF", "MS \u30B4\u30B7\u30C3\u30AF", "IPAGothic"],
    "Ume P Gothic":  ["MS PGothic", "\uFF2D\uFF33 \uFF30\u30B4\u30B7\u30C3\u30AF", "MS P\u30B4\u30B7\u30C3\u30AF", "IPAPGothic"],
    "Ume UI Gothic": ["MS UI Gothic"],
    "Ume Mincho":    ["MS Mincho", "\uFF2D\uFF33 \u660E\u671D", "MS \u660E\u671D", "IPAMincho"],
    "Ume P Mincho":  ["MS PMincho", "\uFF2D\uFF33 \uFF30\u660E\u671D", "MS P\u660E\u671D", "IPAPMincho"],
}
sans = ["Meiryo", "\u30E1\u30A4\u30EA\u30AA", "Meiryo UI", "Yu Gothic", "\u6E38\u30B4\u30B7\u30C3\u30AF", "Yu Gothic UI",
        "SimHei", "\u9ED1\u4F53", "Microsoft YaHei", "\u5FAE\u8F6F\u96C5\u9ED1",
        "Microsoft JhengHei", "\u5FAE\u8EDF\u6B63\u9ED1\u9AD4", "Malgun Gothic", "\uB9D1\uC740 \uACE0\uB515",
        "Gulim", "\uAD74\uB9BC", "GulimChe", "\uAD74\uB9BC\uCCB4", "Dotum", "\uB3CB\uC6C0", "DotumChe", "\uB3CB\uC6C0\uCCB4"]
serif = ["Yu Mincho", "\u6E38\u660E\u671D", "SimSun", "\u5B8B\u4F53", "NSimSun", "\u65B0\u5B8B\u4F53",
         "FangSong", "\u4EFF\u5B8B", "FangSong_GB2312", "KaiTi", "\u6977\u4F53", "KaiTi_GB2312", "DFKai-SB", "\u6A19\u6977\u9AD4",
         "MingLiU", "\u7D30\u660E\u9AD4", "PMingLiU", "\u65B0\u7D30\u660E\u9AD4",
         "Batang", "\uBC14\uD0D5", "BatangChe", "\uBC14\uD0D5\uCCB4", "Gungsuh", "\uAD81\uC11C", "GungsuhChe", "\uAD81\uC11C\uCCB4"]
m = {}
for fam, names in ume.items():
    for n in names: m[n] = fam
m.update({"Liberation Mono": "Ume Gothic", "Liberation Sans": "Ume P Gothic", "Liberation Serif": "Ume P Mincho"})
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
          "", "[HKEY_CURRENT_USER\\Software\\Wine\\Explorer\\Desktops]", f'"shell"="{desktop}"',
          # As FontRegistry.kt: DirectWrite (NW.js, Electron, Direct2D engines) reads this list, not the folder.
          "", "[HKEY_LOCAL_MACHINE\\Software\\Microsoft\\Windows NT\\CurrentVersion\\Fonts]"]
lines += [f'"{n} (TrueType)"="{f}"' for f, n in (
    ("ume-pgo4.ttf", "Ume P Gothic"), ("ume-pmo3.ttf", "Ume P Mincho"), ("ume-tgo4.ttf", "Ume Gothic"),
    ("ume-tmo3.ttf", "Ume Mincho"), ("ume-ugo4.ttf", "Ume UI Gothic"),
    ("NotoSansCJK-Regular.ttc", "Noto Sans CJK JP"), ("NotoSerifCJK-Regular.ttc", "Noto Serif CJK JP"))] + [""]
open(out, "w", encoding="utf-16").write("\r\n".join(lines))
PY
    wine regedit /S "$(winepath -w "$tmp/vn.reg")" >> "$tmp/wineboot.log" 2>&1
    wineserver -w
    if ! grep -q 'Ume Gothic' "$pfx/user.reg"; then echo "registry import failed" >&2; exit 1; fi
else
    WINEDEBUG=-all wine reg add 'HKCU\Software\Wine\Drivers' /v Audio /d pulse /f > /dev/null 2>&1
    wineserver -w
fi
# Crashes: no winedbg dialog waiting for a click; the backtrace goes to the log instead.
WINEDEBUG=-all wine reg add 'HKCU\Software\Wine\WineDbg' /v ShowCrashDialog /t REG_DWORD /d 0 /f > /dev/null 2>&1
wineserver -w
echo "plain=$plain wine=$wine desktop=$desktop created=$(date -Is)" > "$pfx/.vnlab-prefix"
echo "Prefix ready: $pfx ($(( $(date +%s) - t0 )) s)"
