# Merge Plan

## Branch state (2026-12-01)

| Branch | Ahead of `5.0` | Notes |
|--------|----------------|-------|
| `claude/visual-novel-winlator-compat-2xmuv8` | 8 commits | Base for the features branch. |
| `claude/winlator-vn-features-2hu48b` | 10 commits | Contains all compat commits + 2 own feature commits. |

## Merge order

1. Merge **compat** into `5.0` first (smaller, lower risk, features depends on it).
2. Merge **features** after, resolving conflicts if compat gained new commits meanwhile.
3. After each merge: CI must be green before the next one.

Agents should periodically merge `5.0` into their branch so conflicts are resolved by them, not by the PM.

## Merge checklist

- [ ] Branch up to date with `5.0`, no conflicts
- [ ] `build.yml` green (native tests + APK build)
- [ ] Spot review done per `REVIEW_CHECKLIST.md`; findings in `ISSUES.md` are resolved or accepted
- [ ] Agent doc updated with what was delivered
- [ ] Entry added to `PM_LOG.md`
