# Agent helper scripts

Small local helpers referenced by `AGENTS.md` and `docs/VERIFICATION.md`.

## `check-local.sh`

The cheap, no-device gate before every commit/merge:

```sh
bash tools/agent/check-local.sh
```

It runs `git diff --check`, the locale resource test, all `tests/test_*.py` host tests (`.reg`
tests are skipped when no `javac` is installed), the byte-for-byte suite contract check
(`SuiteApi.kt` vs `../VNlator-Test-Suite`) and the compatibility-list `check.py` when the
sibling repos exist. Missing siblings are reported as `SKIP`, not failure.

It does **not** run Gradle/Android tests, X++ host tests, VN lab, VNprobe or device tests; see
`docs/VERIFICATION.md` for those.

## `device-slot.sh`

Only one visual novel (and one device batch) can run on the owner's phone at a time:

```sh
bash tools/agent/device-slot.sh status
bash tools/agent/device-slot.sh acquire "batch-2027-01-01-<topic>"
# ... owner runs the single batch ...
bash tools/agent/device-slot.sh release
```

The lock is a directory under `$TMPDIR` (override with `VNLATOR_DEVICE_LOCK`). Release it even
when a batch fails. `acquire` exits 1 when the slot is held. The script is only a coordination
guard; it does not start or control games itself.
