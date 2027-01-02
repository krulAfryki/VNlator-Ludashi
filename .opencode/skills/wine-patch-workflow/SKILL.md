---
name: wine-patch-workflow
description: Use when creating, verifying, documenting or shipping a Wine 11.9 compatibility fix in wine-patches/ for VNlator-Ludashi.
---

# Wine patch workflow

How to make, test, document and hand off a Wine compatibility fix against **Wine 11.9** in
`wine-patches/`. Read first: `AGENTS.md`, `project-management/BRIEFING_COMPAT.md`,
`docs/STATUS.md`, `docs/FINDINGS.md`, `docs/ARCHITECTURE.md`, `docs/VERIFICATION.md`,
`tools/vnlab/README.md`, `wine-patches/README.md`.

## 1. Shape of a patch

- One directory per DLL: `wine-patches/<dll>/NNNN-<slug>.patch` (e.g.
  `wine-patches/quartz/0035-...patch`).
- Patches are against upstream tag `wine-11.9` (`WINE_TAG` in
  `.github/scripts/build-wine-patches.sh`); CI applies **all** `wine-patches/*/*.patch` in
  sorted order with `git apply`. Patches must apply cleanly together.
- Numbering is per DLL: take the next free `NNNN` after `ls wine-patches/<dll>/`; keep numbers
  gapless if practical, never reuse/drop another patch's number. Follow-up patches are new
  numbers, not edits to old ones once shipped, unless the old one never shipped and is the same
  fix.
- Use normal upstream-style patch content (`diff --git`, `---`/`+++`, trailing newline). Do not
  mix unrelated changes. A patch may add source files (`Makefile.in` is regenerated in the
  arm64ec build).
- Static libraries (e.g. `strmbase`) are linked into other DLLs: they need **no** `MODULES`
  entry, but still need a README row. Programs in `MODULES` carry `.exe`; OCX/ACM modules carry
  `.ocx`/`.acm`.
- Do **not** change the interface to unix libraries: `build-wine-patches-arm64ec.sh` rejects
  patches touching `unixlib.h`. Unix `.so` files are the runtime's own (NDK-built); fixes there
  are hash-guarded byte patches in `app/src/main/assets/wine_binary_patches/<runtime>.json`
  (validated by `.github/scripts/check-binary-patches.py`), not source patches.
- Generated/downloaded assets (`app/src/main/assets/wine_patches/`, APKs, logs, screenshots)
  never get committed. Never touch signing, `app/vnnlator-debug.keystore`, signing configs or
  `applicationId`.

## 2. Adding a new DLL to the build

`MODULES=(...)` in `.github/scripts/build-wine-patches.sh` lists every built module for **both**
architectures (`build-wine-patches-arm64ec.sh` reads that same line). Add the new DLL name there
only when the patch touches a DLL not already listed; do not remove existing entries (keep
`gdi32`, `msvcrt` stays out until its runtime check passes). If the module is audio/x87-heavy,
consider adding it to `SSE_MODULES` (SSE build flags) — only where already justified/measured.

When adding a DLL to `MODULES`:

1. Run the ARM64EC reference update once per module/runtime change:
   ```sh
   bash .github/scripts/build-wine-patches-arm64ec.sh --update-reference
   ```
   It reads `wineURL`/`wineSHA256` from `app/build.gradle`, downloads the bundled runtime,
   strips the shipped DLLs and runs `.github/scripts/check-arm64ec-dlls.py reference ...`, which
   writes `.github/scripts/wine-arm64ec-reference.json`. Commit that JSON with the patch.
   It needs a Linux x86_64 host and downloads the llvm-mingw toolchain (set `LLVM_MINGW=` to
   reuse an unpacked toolchain). If you cannot run it offline/on phone, say so clearly; CI's
   arm64ec build fails on any module missing from the reference. If a patch intentionally adds
   an export, add it to `NEW_EXPORTS` in `.github/scripts/check-arm64ec-dlls.py`.
2. Keep the ARM64EC check clean: no new DLL imports except those listed in `NEW_DEPENDENCIES`;
   same exports/machine layout as the shipped runtime otherwise.

## 3. Conflict check before writing

```sh
# Existing patches in the same DLL, files they touch
ls wine-patches/<dll>/
grep -h '^+++ b/' wine-patches/<dll>/*.patch | sort -u

# Search for a function/line you intend to change across all patches
grep -rn 'function_or_symbol' wine-patches/
grep -n 'MODULES=' -A2 .github/scripts/build-wine-patches.sh
```

- If another open patch touches the same file/function, coordinate: rebase one after the other
  or combine into one packet. Record the order in `wine-patches/README.md` if they depend on
  each other (e.g. `evr/0002` and `mf*/0001` belong together).
- Check `wine-patches/README.md` for an existing patch that already addresses the same root
  cause; extend with a new numbered patch only when behaviour/verification changes.

## 4. Document the patch (required)

Add a row to the table in `wine-patches/README.md` (format follows existing rows):

```markdown
| `<dll>/NNNN-<slug>.patch` | <game/engine symptom>; <root cause>. <fix and limits>. <test/repro: VNprobe `...`, `tools/vnlab/repro/...`, Wine test `...`>. |
```

Include: game/engine or API path, root cause, how to verify (VNprobe test id, repro path, Wine
conformance test), and possible side effects/limits. Update existing rows only to correct facts
or mark follow-ups. Also update `docs/FINDINGS.md` for durable evidence, `docs/STATUS.md` for
status/open work, and `project-management/COMPAT_AGENT.md` briefly after meaningful work.

## 5. Verify locally where possible

Cheapest first; report pass/fail/skip honestly with the reason:

```sh
git diff --check
bash tools/agent/check-local.sh
```

On a Linux lab host with `/opt/vnlab` (not the phone):

```sh
# rebuild + overlay patched i386 DLLs from wine-patches/ (tree reset, all patches applied)
tools/vnlab/apply-patches.sh <dll>
# experimental private Wine copy (do not disturb the shared install)
tools/vnlab/apply-patches.sh --clone me <dll>

# Wine conformance tests for every DLL touched; compare with pristine 11.9
tools/vnlab/winetest.sh <dll> [unit...]
tools/vnlab/winetest.sh --vanilla <dll> [unit...]

# API checks and a real repro
tools/vnlab/vnprobe.sh -- <test-prefix> [<test-prefix>...]
tools/vnlab/run.sh --prefix NAME --locale ja --timeout 120 \
    --keys "sleep 15; click 640 500; shot after" game.exe
tools/vnlab/screencheck.py <shots-dir>
```

Notes:
- `apply-patches.sh` re-applies `wine-patches/` from scratch each run (puts new/edited patches
  into effect); no args builds all `MODULES`. `winetest.sh` rebuilds/apply patches unless
  `--no-build`/`--no-apply`. Export patches from the lab tree carefully: the tree is reset on
  the next build.
- Make sure other units/DLLs do not regress vs `--vanilla`; VNprobe subsets like `ds.play mf.`
  keep iterations fast.
- The lab has **no GPU, no X++/Box64/FEX, no ntdll byte patches** (`tools/vnlab/README.md`,
  *Known differences from the phone*). It proves media/API/locale/registry logic, not GPU,
  real playback speed, emulator or arm64ec runtime behaviour.
- On the phone/Termux, only host checks (`check-local.sh`, Python) run; lab scripts need
  `/opt/vnlab` on Linux. State "not run (no lab host)" instead of implying a pass.

## 6. When app code must also change

- Wine patches are compiled and bundled by CI; a **patch-only** fix needs no APK build once
  published: the app's "Update Wine patches & VN Probe" (`VnUpdates`, `WinePatchOverlay`)
  downloads `vn-patches.zip` + manifest from release `vn-patches-latest` and overlays DLLs.
- Any change under `app/` (Java/Kotlin/C++/resources/native X++) needs an APK build. Builds
  happen **only in GitHub Actions**, only when the owner asks; never build an APK on the phone.
- Do not add app logging without checking `VnLogFilter.needed`; new debug lines stay behind
  existing toggles (`VnMediaDebug`/VN full debug).

## 7. Publishing rule (exact)

- `.github/workflows/wine-patches.yml` triggers on `workflow_dispatch` and push to
  `experimental` (**publishes**) or `agent/**` (**artifact only**). Its `PUBLISH` env is
  `${{ github.ref_name == 'experimental' && '1' || '0' }}`; `publish-vn-patches.sh wine_patches`
  with `PUBLISH=1` updates release `vn-patches-latest` (zip first, then manifest; `run` =
  previous + 1, `parts` records commit per part).
- Therefore work branches never publish; only `experimental` does. **Offline phase: agents
  never push, open PRs, trigger CI or publish** unless the owner explicitly asks. Project config
  denies `git push*`; do not bypass. The orchestrator merges locally into `experimental`; the
  owner decides when to push/build/publish.
- Online, use `[skip ci]` only for docs/lab-only commits with no Wine patch, WoWBox64, VNprobe
  or app-source change; never use it when a patch needs building/publishing.

## 8. Handoff report

Report back to the orchestrator:
- files changed + commit hashes (`agent/<topic>` branch, worktree only);
- root cause and evidence (log lines, lab/VNprobe/repro/Wine test output);
- checks run with pass/fail/skip and why (e.g. no `/opt/vnlab`, no GPU/phone);
- conflicts/dependencies with other patches; whether `MODULES`/ARM64EC reference was updated;
- side effects/risks;
- what still needs a phone test: game/scene, what "fixed" looks like, build + patch set needed.
- Do not claim a phone/Gradle/CI check ran when it was skipped or only inferred.
