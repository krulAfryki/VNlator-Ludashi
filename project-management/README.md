# Project Management

This directory is run by the **Project Manager (PM) agent**. It is the single place where merge decisions, reviews, release candidates and open issues are tracked.

## Roles

| Role | Branch | Doc | Writes to this folder? |
|------|--------|-----|------------------------|
| Project Manager | `5.0` (main) via PM branch | this folder | Yes – owns everything here |
| Features agent | `claude/winlator-vn-features-2hu48b` | [FEATURES_AGENT.md](FEATURES_AGENT.md) | Only its own file, and only when the PM says so |
| Compatibility agent | `claude/visual-novel-winlator-compat-2xmuv8` | [COMPAT_AGENT.md](COMPAT_AGENT.md) | Only its own file, and only when the PM says so |

> The default branch of the repo is `5.0`; it acts as "main" throughout these docs.

## Files

- [PM_LOG.md](PM_LOG.md) – chronological log of what the PM did and is doing.
- [MERGE_PLAN.md](MERGE_PLAN.md) – branch state, merge order, merge checklist.
- [RELEASE_PROCESS.md](RELEASE_PROCESS.md) – how a release candidate (RC) is built via GitHub Actions.
- [REVIEW_CHECKLIST.md](REVIEW_CHECKLIST.md) – what the PM spot-checks in agent code.
- [ISSUES.md](ISSUES.md) – bugs and quality findings, open and resolved.
- [FEATURES_AGENT.md](FEATURES_AGENT.md) / [COMPAT_AGENT.md](COMPAT_AGENT.md) – per-agent work journal and guidelines.

## Ground rules

1. Agents never push to `5.0`. Only the PM merges.
2. The PM does not edit agent files unless explicitly told to; agents do not edit PM files.
3. PM review is a **spot check** of risky areas (native code, patches, CI, signing, data migration), not a full audit.
4. Every merge and RC gets an entry in `PM_LOG.md`.
