---
name: vn-compat-queue
description: Use when picking the next visual novels to test, planning a phone compatibility batch, recording test results, or routing owner logs into triage and batch orchestration.
---

# VN compatibility queue and test batches

How to choose new games to test, run them on the owner's phone (one VN at a time, batches of
**at most 20 VNs/day**), record honest results and feed owner logs back into triage and batch
planning. Read first: `AGENTS.md`, `docs/VERIFICATION.md`, `docs/INTEGRATIONS.md`,
`docs/GIT_WORKFLOW.md`, `docs/STATUS.md`, `project-management/AGENT_BRIEFING.md`,
`project-management/TEST_RUNS.md`, `tools/vnlab/catalog.md` (free/official trials by engine).

## Inputs (sources of truth)

| Source | Use | Write? |
|---|---|---|
| `docs/TEST_QUEUE.md` + `docs/test-queue.json` | Curated list of games to try next; read the file's own schema/notes before filtering | Yes, via reviewed doc commit (keep both in sync) |
| `~/projects/VNlator-Compatibility-list/tested.json` | Public "works/broken/untested" state and published notes | **Read-only for agents** — only the owner's phone publishes it with its token |
| `docs/STATUS.md` | Game status table, open work, VN report debug checklist | Update status/open work with evidence |
| `project-management/TEST_RUNS.md` | Ledger of device/emulator/lab batches | Append/update via orchestrator |
| `project-management/COMPAT_AGENT.md`, `FEATURES_AGENT.md`, `PM_LOG.md` | Role journals | Each role updates its own journal |

**Queue files** (`docs/TEST_QUEUE.md`, `docs/test-queue.json`) are maintained as a reviewed
doc pair. Expected entry fields (confirm the actual keys/schema in the file once present):
`title` (unique, matching the public list title), optional `aliases`, `vndb`, `engine` (e.g.
KiriKiri, BGI, Siglus, Unity, CatSystem2, AdvHD, NScripter, AliceSoft), `priority`
(high/normal/low or numeric), `batch` (batch id or `next`), `status`
(queued/in-progress/tested/blocked/skip), plus `reason`/`notes`/`source` to justify the pick.
Filter by batch, priority and engine; inspect keys first instead of assuming a top-level shape:

```sh
python3 - <<'PY'
import json
q = json.load(open("docs/test-queue.json"))
rows = q if isinstance(q, list) else next((v for v in q.values() if isinstance(v, list)), [])
print("top-level:", list(q) if isinstance(q, dict) else "list", "entries:", len(rows))
if rows: print("keys:", sorted(rows[0]))
batch, want_engine = "next", "BGI"   # change as needed
for r in rows:
    status = str(r.get("status", "")).lower()
    if r.get("batch") == batch and r.get("engine") == want_engine and status in ("queued", "open", "pending"):
        print(r.get("priority"), r.get("engine"), r.get("title"))
PY
```

If the queue files are not present yet, build the candidate list from `docs/STATUS.md` open work
and `tested.json` entries with `status` `untested`/`broken`/`minor`; still record the batch in
`TEST_RUNS.md`.

**Public list checks** (read-only):

```sh
python3 ../VNlator-Compatibility-list/check.py   # validation only; never publish
python3 - <<'PY'
import json
d = json.load(open("../VNlator-Compatibility-list/tested.json"))
for g in d["games"]:
    if g["status"] in ("untested", "broken", "minor"):
        print(g["status"], g.get("movies"), g["title"], "|", g.get("note", ""))
PY
```

`tested.json` schema 1 entries: `title` (unique), `aliases` (<=20), `vndb` (`vNNN` or empty),
`status` (`works|minor|broken|untested`), `movies` (`works|broken|none|unknown`), `note`
(<=300 chars, no private data), `build`, `date`. Treat it as published state, not as proof of
the latest code; the bundled `app/src/main/assets/testlab/tested.json` is a stale fallback
snapshot (do not hand-edit). Agents never write `tested.json`, never invent results, never
handle its token.

## Selection rules

- Pick games that answer a question: a reported bug, a recent fix needing confirmation, or an
  engine/movie path with no coverage. Prefer free/official trials (`tools/vnlab/catalog.md`)
  and games already installed/known on the owner's device.
- Avoid games the public list and `docs/STATUS.md` show as working unless they are a regression
  check for a changed patch/runtime; avoid testing what host/lab can answer.
- **No copy-protected or cracked copies.** Skip/close titles with DRM wrappers, patched exes,
  cracks, keygens or "abandonware" rips. `core/Protection.kt` only informs; never analyse,
  fake or remove protection. Ask for an original/retail copy or official trial.
- Batch size: **<=20 VNs per day**, with one VN running at a time. Keep a small regression set
  (games that worked before) plus the new failures/changes; put the cheapest/highest-value
  cases first.
- Every batch line states: game/title, why it is in the batch, expected "fixed" result, build
  and patch set prerequisites, and any special shortcut setting (emulator preset, locale,
  DirectDraw wrapper, component install, Fit game window).

## Running a batch (one VN at a time)

1. **Plan first**: write the batch list (working notes; later the ledger entry). Confirm
   app/build + suite `api`/`VERSION` match if using the suite; decide manual VN run vs suite run.
2. **Acquire the single-device slot before scheduling/starting any device run**:
   ```sh
   bash tools/agent/device-slot.sh status
   bash tools/agent/device-slot.sh acquire "batch-YYYY-MM-DD-<topic>"
   # ... single batch, one VN at a time ...
   bash tools/agent/device-slot.sh release   # always release, even on failure
   ```
   The lock is a local directory (`$TMPDIR/vnlator-device-slot.lock` by default). Never launch a
   second VN while the slot is held; never hold it while idle.
3. **Phone run** (owner executes, or the owner-approved test flow):
   - Manual: start one game from the library; enable Settings → Logs → "VN debug" or "VN full
     debug" only when the batch needs it (full debug is verbose; performance log stays clean);
     VN Probe shortcuts are opt-in (`D:\vnprobe-log.txt`, 64-bit `D:\vnprobe64-log.txt`).
   - Suite test mode: Compatibility test mode on, suite downloaded/verified, permissions
     (storage, notification, overlay), screen on/charging/cool (<43 °C pauses), >=1 GB free;
     choose only games needing phone proof; time limit default 10 min (3-5 known early crashes,
     10-20 story movies), tries <=3, `afterMovie` default stops after first story movie; do not
     relaunch manually; use Continue/Retry failed rather than starting over.
   - Never modify game files, settings or wrapper silently; record what was changed and why.
4. **When the run is done**: export/pull the suite report zip
   (`files/testlab/runs/<id>/{report.json,report.txt,*.zip}`) or collect the owner's logs via
   Share logs / `LogView` folder. Release the device slot.
5. **Logs → triage**: run the `vn-log-triage` skill (`python3 tools/agent/vnlog.py <log>`), make
   a privacy-safe snippet and layer classification, cluster with other owner reports into a bug
   batch, and feed worker packets (with acceptance checks and phone re-test needs). Keep logs
   out of the repo.
6. **Record results** in `project-management/TEST_RUNS.md` using its format:
   ```
   ## <YYYY-MM-DD> — <batch title / id>
   - Device: <model / SOC / GPU / Android>
   - Build: app build=<...> commit=<...> patches=<...>; suite api=<...> commit/run=<...>
   - Check: check-local (<pass/fail/skip>) ; lab/probe: <command -> result> ; CI run: <id>
   - Games: <game> — <outcome/status/movies> — <what it proves / next action>
   - Artifacts: <private report zip filename + sha256 if recorded>
   - Follow-ups: <fixes/issues/owner decisions>
   ```
   Update `docs/STATUS.md` (game status/open work), the queue entry if present, and the role
   journal; update `docs/FINDINGS.md` only for durable evidence. Public list updates: the owner
   publishes selected entries per game from the phone only; agents prepare notes.
7. **Hygiene**: never commit logs, screenshots, zips, report artifacts, device serials, tokens
   or personal data; no model/agent names in docs/commits; run `git diff --check` and
   `bash tools/agent/check-local.sh` before committing doc/ledger changes.

## How owner logs arrive and flow

1. Owner sends a Share-logs zip (`vnlator-logs-<name>.zip`: game sessions of the last 7 days
   capped 64 MB, shortcut/container settings with secrets removed, app crashes last 3 days) or
   files from `<winlator path>/logs/<folder>/`.
2. Keep the files in a private/temp location outside the repo; never rename them into tracked
   paths. Note the session/date and what the owner was doing.
3. Run `vn-log-triage`: helper digest → targeted greps → evidence snippet + layer map.
4. The orchestrator clusters logs/symptoms by layer into a numbered batch, launches worker
   packets (Wine/WoWBox64/X++/app) with snippets, verifies cheapest-first, and requests **one**
   batched phone run only for what needs the phone; the batch result lands back in
   `TEST_RUNS.md`/`docs/STATUS.md`.
5. Re-test fixed games in the next batch (same one-VN-at-a-time rule); do not mark a game fixed
   from lab/paper evidence alone unless the change cannot affect the phone path.
