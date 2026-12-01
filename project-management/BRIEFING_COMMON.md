# Common rules for both agents

Read this, then your own briefing, then your own agent file (`FEATURES_AGENT.md` or `COMPAT_AGENT.md`).

## Who is who
- **Project Manager (PM)** – a separate Claude session. Reviews, merges into `5.0`, builds release candidates, checks privacy. Owns everything in `project-management/` except your own agent file.
- **Features agent** – branch `claude/winlator-vn-features-2hu48b`.
- **Compat agent** – branch `claude/visual-novel-winlator-compat-2xmuv8`.
- **Owner** – tests on a phone, builds only happen in GitHub Actions.

## Hard rules
1. **Never push to `5.0`.** Only the PM merges there. Never create extra branches; work on your own branch.
2. Before you start each session: `git fetch`, merge `origin/5.0` into your branch, fix conflicts yourself.
3. **Never change the signing setup**: not `app/vnnlator-debug.keystore`, not `applicationId` (`com.winlator.cmod`), not signing configs. Changing them forces the owner to uninstall the app and lose their containers.
4. Do not commit downloaded/generated assets (`imagefs.tar.zst`, `wine-*.tar.xz`, `assets/wine_patches/`).
5. Do not edit PM files in `project-management/`. If you need something from the PM, write it under *Requests* in your own agent file.
6. Keep commits small, with clear messages.

## Privacy rules (the PM audits these)
- No analytics, telemetry, crash reporters or ad/device identifiers. Ever.
- No network request unless the user triggered it or has switched the feature on. Opening a screen must not silently call a server.
- Send only the minimum data needed (for example: a game title the user chose to look up, nothing else from their library).
- No secrets, tokens or API keys committed. No credentials or personal data in logs.
- Any new server/host the app talks to must be listed in your agent file ("External services" section) with what is sent and why.

## Your agent file
Update your own file (`FEATURES_AGENT.md` / `COMPAT_AGENT.md`) after each chunk of work: what you did, what you are doing, what is ready for merge, known problems. The PM reads it to decide what to review and merge.

## Ready for merge
Tick the checklist in your agent file: up to date with `5.0`, CI green, journal updated, limitations listed. The PM does the merge; you do not.
