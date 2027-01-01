#!/data/data/com.termux/files/usr/bin/bash
# Local, no-device verification gate for VNlator agents.
# Runs cheap host checks, suite contract comparison and compatibility-list validation.
# Usage: bash tools/agent/check-local.sh
set -u

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT" || exit 1

fails=0

run() {
  name="$1"; shift
  echo "== $name"
  if "$@"; then
    echo "PASS: $name"
  else
    echo "FAIL: $name"
    fails=$((fails + 1))
  fi
}

echo "== repo: $ROOT ($(git rev-parse --abbrev-ref HEAD 2>/dev/null || echo 'no git'))"

run "git diff --check" git diff --check

if command -v python3 >/dev/null 2>&1; then
  run "locale resources" python3 app/src/test/scripts/test_locales.py
  run "devicetest host tests" python3 tools/devicetest/test_device.py

  for t in tests/test_*.py; do
    [ -e "$t" ] || continue
    base="$(basename "$t")"
    if [[ "$base" == test_reg_* ]] && ! command -v javac >/dev/null 2>&1; then
      echo "SKIP: $base (javac not installed; install a JDK to run .reg host tests)"
      continue
    fi
    run "host test: $base" python3 "$t"
  done
else
  echo "SKIP: python3 not found"
fi

# Test-suite contract: SuiteApi.kt must be byte-for-byte identical in both repos.
SUITE_REPO="${VNLATOR_SUITE_REPO:-$ROOT/../VNlator-Test-Suite}"
APP_API="$ROOT/app/src/main/java/com/winlator/cmod/suite/SuiteApi.kt"
SUITE_API="$SUITE_REPO/api/src/main/kotlin/com/winlator/cmod/suite/SuiteApi.kt"
if [ -f "$SUITE_API" ]; then
  if cmp -s "$APP_API" "$SUITE_API"; then
    echo "PASS: suite contract SuiteApi.kt identical"
  else
    echo "FAIL: SuiteApi.kt differs between app and suite ($SUITE_API)"
    diff -u "$APP_API" "$SUITE_API" | head -40
    fails=$((fails + 1))
  fi
else
  echo "SKIP: suite contract (no sibling clone at $SUITE_REPO)"
fi

# Public compatibility list format check.
LIST_REPO="${VNLATOR_LIST_REPO:-$ROOT/../VNlator-Compatibility-list}"
if [ -f "$LIST_REPO/check.py" ]; then
  run "compatibility list check.py" python3 "$LIST_REPO/check.py"
else
  echo "SKIP: compatibility list check (no sibling clone at $LIST_REPO)"
fi

if [ "$fails" -eq 0 ]; then
  echo "== all local checks passed"
else
  echo "== $fails local check(s) failed"
fi
exit "$fails"
