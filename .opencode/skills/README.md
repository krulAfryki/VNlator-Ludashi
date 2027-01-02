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

## Conventions

- Skills are short and concrete; verify commands/flags against the repo or scripts before
  relying on them. `tools/agent/vnlog.py` and `docs/TEST_QUEUE.md`/`docs/test-queue.json` are
  companion helpers; skills describe their expected interface and fall back to documented
  greps/status files when a helper is not present.
- Hard rules apply everywhere: offline/no push, builds only in GitHub Actions when the owner
  asks, never change signing/`applicationId`, never commit generated/downloaded assets or owner
  logs/screenshots, no copy-protection analysis, no model/agent names in files/commits.
- Batch orchestration and Termux app-CLI skills are maintained separately at the top level.
