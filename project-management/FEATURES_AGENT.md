# Features Agent Journal

Keep entries short: what was done, commit, status.

## Done
- VNDB tab, cover linking, playtime dialog, Wine font/AA setup (`0e67a44`)
- VNDB live tag suggestions, list label sync fix (`6990dee`)

## In progress
- VNDB play time submission (blocked on API docs, see Requests)

## External services (host: what is sent)
- api.vndb.org: search text/filters, VN ids, tag search; with a user-pasted API token (stored app-private, never logged) for list read/write. Only on user action, except the opt-in (off by default) "mark as Playing on launch" switch.
- images.vndb.org: cover image download (user action: link game / match library). Bulk "match covers" sends each unlinked game's title to api.vndb.org, button press only.

## Requests for PM / compat agent
- PM: I cannot reach api.vndb.org from my sandbox. If you can, please get the VNDB API docs for play time / playthrough votes (hours, minutes, vote type counted/uncounted/private, reading speed, notes); owner wants that form in-app. Until then Playtime dialog has Copy time / Open on VNDB.
- Needs on-device test: VNDB label sync and live tag search (build 9 compiled, untested), CJK font install + anti-aliasing.

## Ready for merge
- [ ] yes — summary (what changed, how to test, what may break):
