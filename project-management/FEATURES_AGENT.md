# Features Agent

- **Branch:** `claude/winlator-vn-features-2hu48b`
- **Mission:** add new features to the app that benefit visual novel play (e.g. VNDB integration, playtime tracking, library UX).
- **Reports to:** Project Manager (see [README.md](README.md)).

## Guidelines

1. Work only on your branch; never push to `5.0`.
2. Regularly merge `5.0` into your branch and resolve conflicts yourself.
3. Keep commits small with clear messages; one feature per commit where possible.
4. Do not touch Wine patches / media pipeline – that belongs to the compat agent. If you need a change there, note it under *Requests* below.
5. Network features: timeouts, error handling, no hard-coded secrets, nothing blocking the UI thread.
6. Keep existing containers/settings working (backwards compatible migrations).
7. Make sure CI (`build.yml`) is green before asking for a merge.
8. Update this file after each meaningful chunk of work.

## Work journal

| Date | Work | Commit | Status |
|------|------|--------|--------|
| (pre-PM) | VNDB tab, VNDB cover linking, playtime dialog, Wine font/anti-aliasing setup | `0e67a44` | Done |
| (pre-PM) | VNDB live tag suggestions, list label sync fix, VNDB section in playtime dialog | `6990dee` | Done |

## Currently working on

_Not yet assigned._

## Requests / questions for PM or other agent

_None._

## Ready-for-merge checklist

- [ ] Up to date with `5.0`
- [ ] CI green
- [ ] Journal updated
- [ ] Known limitations listed below

## Known limitations

_None recorded._
