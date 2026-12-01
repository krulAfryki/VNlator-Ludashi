# Compatibility Agent

- **Branch:** `claude/visual-novel-winlator-compat-2xmuv8`
- **Mission:** improve compatibility of visual novels (and their media: video, audio, fonts) under Wine/Winlator.
- **Reports to:** Project Manager (see [README.md](README.md)).

## Guidelines

1. Work only on your branch; never push to `5.0`.
2. Regularly merge `5.0` into your branch and resolve conflicts yourself.
3. Every Wine/DLL patch must be reproducible in CI and documented: what game/engine it fixes, root cause, how to verify.
4. Prefer fixes that are narrow and low risk for non-VN games; flag anything that could affect other titles.
5. Keep debug/logging behind a toggle; no log spam in default builds.
6. Don't implement UI features – that belongs to the features agent. Note requests below.
7. Make sure CI (`build.yml`) is green before asking for a merge.
8. Update this file after each meaningful chunk of work.

## Work journal

| Date | Work | Commit | Status |
|------|------|--------|--------|
| (pre-PM) | Demote GStreamer GL elements (later reverted) | `8469ef7`, `edf2f01` | Reverted |
| (pre-PM) | Debug APK workflow, bundle vanilla Wine 11.9 as default, VN media debug toggle | `7cb44c4`, `f5acae2` | Done |
| (pre-PM) | Patch Wine quartz VMR9 for KiriKiri movies; build patched DLLs in CI | `e422b2d` | Done |
| (pre-PM) | Patch Wine qasf: one thread per ASF stream | `2c67049` | Done |
| (pre-PM) | Fixed debug signing key; CLAUDE.md handoff | `3eeaf30` | Done |
| (pre-PM) | Fix white rectangle over child-window video; trim debug log spam | `c7a1780` | Done |

## Currently working on

_Not yet assigned._

## Compatibility matrix (games / engines tested)

| Game / engine | Issue | Status |
|---------------|-------|--------|
| KiriKiri movies | VMR9 / ASF playback | Patched |

## Requests / questions for PM or other agent

_None._

## Ready-for-merge checklist

- [ ] Up to date with `5.0`
- [ ] CI green
- [ ] Patches documented above
- [ ] Journal updated
