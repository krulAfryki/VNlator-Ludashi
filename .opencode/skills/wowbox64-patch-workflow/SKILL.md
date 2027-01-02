---
name: wowbox64-patch-workflow
description: Use when adding, verifying, documenting or shipping a WoWBox64 (Box64) compatibility fix in wowbox64-patches/ for VNlator-Ludashi.
---

# WoWBox64 patch workflow

How to make, test, document and hand off a patch for the patched **WoWBox64 0.4.5-vn**
(`wowbox64.dll`, Box64 commit `37a6acf7ad84c411861ce776d7dd145f2c53784d`, main "0.4.5") in
`wowbox64-patches/`. Read first: `AGENTS.md`, `project-management/BRIEFING_COMPAT.md`,
`docs/STATUS.md`, `docs/FINDINGS.md`, `docs/ARCHITECTURE.md`, `docs/VERIFICATION.md`,
`wowbox64-patches/README.md`, `tools/vnlab/wowbox64/README.md`, and the app files named below.

## 1. Shape of a patch

- Flat series: `wowbox64-patches/NNNN-<slug>.patch` (e.g. `0039-...patch`). One patch per
  logical bug. Take the next number after `ls wowbox64-patches/` (currently up to `0038`);
  never renumber/reuse existing patches once shipped.
- Patches apply with `git apply --whitespace=nowarn` in sorted filename order to the pinned Box64
  commit (`.github/scripts/build-wowbox64.sh`). Keep them independent or explicitly ordered;
  avoid overlapping hunks with other patches.
- `tools/vnlab/wowbox64/trial/` holds ARM-lab-only experiments; CI's ARM lab copies them as
  `wowbox64-patches/9000-*.patch` **inside the CI job only**. Never move a trial patch into
  `wowbox64-patches/` until it is accepted, tested and documented.
- Generated/downloaded assets (`app/src/main/assets/wowbox64/wowbox64-0.4.5-vn.tzst`,
  `wowbox64-vn-manifest.json`, build output, logs, `.tzst`) are gitignored and never committed.
  Never touch signing, signing configs or `applicationId`.

## 2. Avoid duplicate / conflicting patches

```sh
ls wowbox64-patches/
grep -n '^+++ b/' wowbox64-patches/*.patch            # files/functions already touched
grep -rn 'function_or_symbol' wowbox64-patches/       # same code area?
```

- Check upstream Box64 code (the build tree or `BOX64_COMMIT`) and the README table for an
  existing fix with the same root cause. Extend with a new numbered patch only if the
  behaviour/verification really differs.
- Two patches must not touch the same lines/functions (unless one explicitly depends on the
  other and is ordered after it); if they do, combine into one packet or serialise via the
  orchestrator. Do not change an earlier patch's semantics without re-running its listed test.
- Keep the build deterministic and minimal: no build-system changes unless unavoidable; patch
  must apply to the exact commit in `build-wowbox64.sh`.

## 3. Document the patch (required)

Add a row to `wowbox64-patches/README.md` table:

```markdown
| NNNN short name | <what it fixes, root cause, limit> | `<test that fails without it>` |
```

The third column names the concrete test/repro (e.g. `suspend.exe gc nest term`, `smcthreads.c
block`, `rep.c`, `fuzz.c`, a VNprobe test id). If it is speed-only, say so and give the bench
(`bench.c`, `vnk.c`) and measured evidence. Also update:
- the README's *Still wrong in every build (rare)* section if a known limitation is added/removed;
- *Settings that reach the DLL* / app preset notes if environment handling changes;
- `docs/FINDINGS.md` (durable evidence), `docs/STATUS.md` (status/open work) and
  `project-management/COMPAT_AGENT.md` briefly after meaningful work.

## 4. How 0.4.5-vn is built and published

- **Build script** `.github/scripts/build-wowbox64.sh <out.tzst> [--unpatched]`: applies
  `wowbox64-patches/*.patch`, builds `wowbox64` with the pinned llvm-mingw 20260311 toolchain
  (`cmake -DWOW64=1 -DARM_DYNAREC=1 -DARM64=1`), verifies exports/imports/size/PE marker, strips
  and packs a reproducible `.tzst`. Needs an **x86_64** host (git, cmake, ninja, python3, host C
  compiler, curl, tar, zstd); cache via `WOWBOX64_CACHE`. It cannot run on the phone.
- **Package/publish script** `.github/scripts/wowbox64-vn.sh build DIR` writes
  `wowbox64-vn.tzst` + `wowbox64-vn-manifest.json` (`version`, `run`, `time`, `sha`, `source`,
  `sha256`) and, with `PUBLISH=1`, uploads both to release `vn-patches-latest` (archive first,
  then manifest). `bundle DIR` is the APK job: uses the published build when its `source` hash
  matches, else builds locally into `app/src/main/assets/wowbox64/wowbox64-<version>.tzst`.
- **Workflow** `.github/workflows/wowbox64.yml`: triggers on `workflow_dispatch` and push to
  `experimental` or `agent/**` (path filters on `wowbox64-patches/*.patch`,
  `build-wowbox64.sh`, `wowbox64-vn.sh`, the workflow). `PUBLISH` is `1` only when
  `github.ref_name == 'experimental'`; `agent/**` runs upload an artifact only.
  **Agents never push, trigger CI or publish while offline**; only the owner asks for CI/publish.
  The orchestrator merges locally into `experimental`; the owner decides when to push.
- The app ships stock `0.4.4` as default (`DefaultVersion.WOWBOX64`) and 0.4.5-vn as a
  selectable version (`DefaultVersion.WOWBOX64_VN`), bundled in the APK and updatable in-app
  (`core/VnWowBox64.java`: checks manifest `version` and SHA-256, stores `files/vn_wowbox64`,
  uses the newer of download/asset). Patch-only WoWBox64 changes reach the phone through the
  `wowbox64-vn` update; app code changes need an APK build in GitHub Actions.

## 5. App-side constants / version changes

- `app/src/main/java/com/winlator/cmod/core/DefaultVersion.java`:
  `WOWBOX64 = "0.4.4"` (stock default), `WOWBOX64_VN = "0.4.5-vn"`.
- `app/src/main/java/com/winlator/cmod/box64/WowBox64Env.java`: `currentVersion()` migrates a
  saved `"0.4.4-vn"` to `WOWBOX64_VN`; `preset()` sends `BOX64_DYNAREC_STRONGMEM`/`ORDER` only to
  the VN build per `MemoryOrder`; `terminateNumbers()` appends `.` to every `BOX64_` numeric value
  (0.4.4 and older read unterminated values).
- `core/VnWowBox64.java`, `ui/settings/RuntimeSettingsSupport.kt`,
  `xenvironment/components/GuestProgramLauncherComponent.java` pick/bundle the VN build.
- Changing the version string requires updating `DefaultVersion.WOWBOX64_VN`,
  `wowbox64-vn.sh` (`version=` is hardcoded), `wowbox64-patches/README.md` and app assets/manifest
  expectations together; a version bump needs an APK build (CI, owner request). Do not switch
  the default from stock 0.4.4 without an explicit owner decision.

## 6. Test harnesses (paper vs lab vs phone)

Read `tools/vnlab/wowbox64/README.md` before running. Two very different environments:

**qemu (x86_64 host, no ARM hardware)** — semantics/exceptions/threads, never speed/order:
- Setup once: build ARM64 Wine with `tools/vnlab/wowbox64/build-wine-a64.sh <dir>` (needs
  llvm-mingw, ~40 min) and `tools/vnlab/wowbox64/build-exes.sh <exes>`; requires
  `qemu-write-fault.patch` in that Wine. qemu 8.2 breaks patch 0006 (`STLUR`); use qemu 10 via
  `QEMU_A64=...`. Keep `QEMU_CPU=max,sve=off,sme=off` (SVE corrupts continued faults).
- VNprobe CPU/SEH suite on one or more DLLs:
  `WINE_A64=<wine> tools/vnlab/wowbox64/run.sh <work> <wowbox64.dll>...`
  (`PREFIX_ENV="BOX64_...=1."` for settings; truth is host x86 Wine).
- Thread-stop tests: `WINE_A64=<wine> tools/vnlab/wowbox64/suspend.sh <work> <dll>...`
  (modes `gc nest ctx fault term wake`, `MODES`, `RUNS`, `SECONDS_PER_MODE`).
- Self-modifying-code/thread tests: `WINE_A64=<wine> tools/vnlab/wowbox64/smcthreads.sh <work>
  <dll>...` (`MODES`, `SECONDS_PER_MODE`, `SMC_THREADS`); `smc-widen.patch` is test-build only.
- Whole game on a chosen DLL (slow, no GStreamer/Vulkan):
  `WINE_A64=<wine> tools/vnlab/wowbox64/game.sh --dll <wowbox64.dll|.tzst> --preset tso
  --keys "..." game.exe`.

**Real ARM64** — timing, memory order, SMC races, thread order:
- GitHub ARM lab `.github/workflows/arm-lab.yml` (runs only on push to `experimental`; commit
  markers `[micro]`, `[smc]`, `[fexbox]` select subsets; keep at most one active). `fexbox-lab.yml`
  compares FEXCore/WoWBox64. Offline agents cannot trigger these; owner request only.
- On an ARM64 host:
  `tools/vnlab/wowbox64/build-exes.sh <exes>` then
  `tools/vnlab/wowbox64/arm-run.sh <wine-dir> <exes> <work> <wowbox64.dll>...`
  - `ONLY=tso` (~6 min): rep/movs/exc/syswrite/smcret/locklit/lockx/unal across memory order
    modes (patches 0017-0020, 0024, 0032-0034, 0038);
  - `ONLY=fuzz` (<5 min/DLL): random x86 code vs x86 PC values (patches 0023-0029, 0031;
    `fixed-expected/`), plus `fuzz.py run --presets tso,compat --groups 1 --seeds 1:40000 <dll>`
    (uses `WINE_A64`, `QEMU_A64`) / `fuzz.py expect --seeds 1:5000 > fuzz-expected.txt` when
    `fuzz.c` changes;
  - `ONLY=block` (smcthreads block mode), `ONLY=stale` (suspend gc/nest + smcthreads except);
  - default run: full speed/thread/CPU suite; compare against `stock044.dll` when placed next to
    a DLL.
- `bench.c`, `vnk.c`, `micro.c`, `litmus.c` measure speed/order only; ratios are not phone speed.

**Phone proof still required for:** the actual game start/movie/audio/UI, app preset/env
reaching the DLL (`config:` / `x86 memory order:` line in debug log), real Adreno/CPU speed,
and timely fixes under real gameplay. Never present qemu/paper results as phone proof.

## 7. Validation checklist before handoff

```sh
git diff --check
bash tools/agent/check-local.sh
# On x86_64 Linux with deps/cache (never commit the .tzst):
.github/scripts/build-wowbox64.sh /tmp/wowbox64-test.tzst
# qemu/ARM tests as available (README above); record exact commands + results
```

- If the build or lab cannot run (Termux phone, offline without cache), report **SKIPPED** with
  the reason; do not claim a build/test passed from inspection alone.
- Verify the test named in the README row fails on an unpatched build (if runnable) and passes
  with the patch; check the neighbouring tests (`ONLY=tso`, `ONLY=fuzz`, `suspend.sh`,
  `smcthreads.sh`, VNprobe `seh.*`/`cpu.*`) for regressions.
- Update the role journal (`project-management/COMPAT_AGENT.md`) and shared memory as above;
  note paper evidence vs lab evidence vs what still needs a phone test (game/scene, expected
  result, which build/version is required). For lab/CI runs that prove a fix, note it for
  `project-management/TEST_RUNS.md`.
