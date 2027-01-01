#!/data/data/com.termux/files/usr/bin/bash
# Render Android UI screenshots locally with Robolectric (no device, no APK).
# Usage:
#   bash tools/agent/ui-shots.sh --label <name> [--all | TEST_CLASS_OR_METHOD ...]
# With no test arguments, runs the known VN_SHOTS-capable UI test classes.
# PNGs + index.html are written under artifacts/ui-shots/<label>/ (gitignored).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
AAPT2="${PREFIX:-/data/data/com.termux/files/usr}/bin/aapt2"
LABEL="shots-$(date +%Y%m%d-%H%M%S)"
ALL=0
FILTERS=()

while [ $# -gt 0 ]; do
  case "$1" in
    --label) LABEL="${2:?--label needs a value}"; shift 2 ;;
    --all) ALL=1; shift ;;
    -h|--help)
      sed -n '2,8p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
      exit 0 ;;
    --*) echo "Unknown option: $1" >&2; exit 2 ;;
    *) FILTERS+=("$1"); shift ;;
  esac
done

OUT="${VNLATOR_UI_SHOTS_DIR:-$ROOT/artifacts/ui-shots/$LABEL}"
mkdir -p "$OUT"
rm -f "$OUT"/*.png "$OUT"/gradle.log

if [ ! -f "$SDK/platforms/android-35/android.jar" ] || [ ! -x "$AAPT2" ] || ! proot-distro login debian -- bash -c 'command -v javac >/dev/null 2>&1'; then
  echo "UI test dependencies are missing. Run: bash tools/agent/setup-ui-tests.sh" >&2
  exit 1
fi

DEFAULT_CLASSES=(
  com.winlator.cmod.ui.ThemedAlertHostTest
  com.winlator.cmod.widget.hud.HudTest
  com.winlator.cmod.reading.ReadingViewsTest
  com.winlator.cmod.ui.TextPanelTest
  com.winlator.cmod.ui.LogPickerTest
  com.winlator.cmod.ui.library.CompatBadgeTest
  com.winlator.cmod.ui.library.LastStartCardTest
  com.winlator.cmod.ui.settings.CompareDialogTest
  com.winlator.cmod.vndb.VndbAddGameTest
  com.winlator.cmod.core.PanelRefreshTest
)

TEST_ARGS=()
if [ ${#FILTERS[@]} -gt 0 ]; then
  for f in "${FILTERS[@]}"; do TEST_ARGS+=(--tests "$f"); done
elif [ "$ALL" -ne 1 ]; then
  for c in "${DEFAULT_CLASSES[@]}"; do TEST_ARGS+=(--tests "$c"); done
fi

echo "== Rendering UI screenshots -> $OUT"
set +e
proot-distro login debian --shared-tmp -- bash -c "
  cd '$ROOT' && exec env -i \
    HOME=/root \
    PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
    LANG=C.UTF-8 LC_ALL=C.UTF-8 TMPDIR=/tmp \
    ANDROID_HOME='$SDK' ANDROID_SDK_ROOT='$SDK' \
    VN_SHOTS='$OUT' GRADLE_USER_HOME=/root/.gradle \
    bash gradlew :app:testDebugUnitTest \"\$@\" \
      -Pandroid.aapt2FromMavenOverride='$AAPT2' \
      -x downloadBundledWine -x downloadImageFS -x downloadBundledFreedreno \
      -x downloadComponentTools -x preparePulseAudioCpp \
      --no-daemon --max-workers=2 \
      -Dorg.gradle.jvmargs='-Xmx4096m -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8' \
      --no-configuration-cache
" -- "${TEST_ARGS[@]}" > "$OUT/gradle.log" 2>&1
rc=$?
set -e

if [ "$rc" -ne 0 ]; then
  echo "Gradle test run failed (exit $rc). Last lines of $OUT/gradle.log:"
  tail -n 60 "$OUT/gradle.log"
fi

# Gallery + machine-readable list of generated PNGs.
python3 - "$OUT" <<'PY'
import html, pathlib, sys
out = pathlib.Path(sys.argv[1])
shots = sorted(out.glob('*.png'))
index = out / 'index.html'
cards = '\n'.join(
    f'<figure><img src="{html.escape(p.name)}" alt="{html.escape(p.stem)}"><figcaption>{html.escape(p.stem)}</figcaption></figure>'
    for p in shots
)
index.write_text(
    '<!doctype html><meta charset="utf-8"><title>' + html.escape(out.name) + '</title>'
    '<style>body{font-family:sans-serif;background:#222;color:#eee;margin:20px}'
    'figure{display:inline-block;margin:10px;vertical-align:top}'
    'img{max-width:360px;max-height:360px;border:1px solid #555;background:#111}'
    'figcaption{font-size:12px;margin-top:4px}</style>'
    '<h1>' + html.escape(out.name) + ' — ' + str(len(shots)) + ' screenshot(s)</h1>\n' + cards,
    encoding='utf-8',
)
for p in shots:
    print('SHOT', p)
print('INDEX', index)
PY

if [ "$rc" -eq 0 ]; then
  echo "== UI screenshots done"
else
  echo "== UI screenshots incomplete (tests failed; see $OUT/gradle.log)"
fi
exit "$rc"
