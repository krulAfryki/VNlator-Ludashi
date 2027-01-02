# Project skills

Reusable project skills for VNlator-Ludashi. Each skill lives in
`.opencode/skills/<name>/SKILL.md` with YAML frontmatter (`name`, `description`) and concise
repo-specific instructions (paths, commands, checklists). Load/read the matching skill before
starting that kind of work; follow `AGENTS.md` and `docs/` when anything conflicts.

| Skill | Mainly used by | Purpose |
|---|---|---|
| [`vn-log-triage`](vn-log-triage/SKILL.md) | orchestrator, `compat-worker`, `features-worker`, `tester` | Digest owner VN logs fast, map symptoms to the likely layer, extract privacy-safe evidence snippets without reading logs whole |
| [`wine-patch-workflow`](wine-patch-workflow/SKILL.md) | `compat-worker` | Create/verify/document a Wine 11.9 patch in `wine-patches/`, MODULES + ARM64EC reference rules, lab/probe checks, CI publishing rules |
| [`wowbox64-patch-workflow`](wowbox64-patch-workflow/SKILL.md) | `compat-worker` | Create/verify/document a WoWBox64 0.4.5-vn patch, version/env constants, qemu/ARM lab harnesses, CI/publish rules |
| [`vn-test-suite-workflow`](vn-test-suite-workflow/SKILL.md) | `features-worker`, `compat-worker`, `tester` | Work in `~/projects/VNlator-Test-Suite` and app integration: contract sync, package rules, tests, lab play, publishing/offline flow |
| [`vn-compat-queue`](vn-compat-queue/SKILL.md) | orchestrator, `tester`, `features-worker` | Pick and run new VN compatibility tests from the queue/public list, one VN at a time, record results and route owner logs |
| [`vn-batch-orchestrator`](vn-batch-orchestrator/SKILL.md) | orchestrator | End-to-end batch loop: owner logs → triage → work packets → diff review → cross-fix conflict check → local merge/checks → owner report |
| [`termux-app-cli`](termux-app-cli/SKILL.md) | orchestrator, `tester`, `compat-worker`, `features-worker` | Drive the installed app from Termux (switch-gated localhost API): updates, shortcuts/containers, suite runs, logs/results, device-slot discipline |

## Conventions

- Skills are short and concrete; verify commands/flags against the repo or scripts before
  relying on them. Companion helpers: `tools/agent/vnlog.py` (`docs/LOG_TRIAGE.md`),
  `tools/agent/vncli.py` (`docs/TERMUX_CLI.md`), `tools/agent/test_queue.py`
  (`docs/TEST_QUEUE.md` + `docs/test-queue.json`), `tools/agent/device-slot.sh`.
- Hard rules apply everywhere: offline/no push, builds only in GitHub Actions when the owner
  asks, never change signing/`applicationId`, never commit generated/downloaded assets or owner
  logs/screenshots, no copy-protection analysis, no model/agent names in files/commits.
