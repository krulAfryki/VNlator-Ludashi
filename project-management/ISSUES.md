# Issues & Findings

| ID | Branch | Severity | Description | Status |
|----|--------|----------|-------------|--------|
| – | – | – | No formal review performed yet (code review is paused by owner until setup is done). | – |

Severity: `blocker` (no merge) / `major` / `minor` / `nit`.

## Unverified notes from a first skim (NOT reviewed, to be checked later)

These came from a brief look before the owner asked to pause code checks. Treat as leads, not findings:

- In-app updater appears to point at the upstream repo, not this fork.
- An update check may run when Settings is opened, without the user asking (privacy).
- API keys appear hard-coded in a couple of files.
