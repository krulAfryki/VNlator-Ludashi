# PM Log

Short entries, newest last. Only meaningful actions: merges, fixes, builds, RCs, decisions.

## 2026-12-01
- Created `project-management/` (logs, merge plan, release process, review checklist, agent briefings).
- Release signing: RCs use a real release key (secrets); debug builds keep the fixed debug key.
- Debug build of compat `b0e0530`: run #12 passed (artifact `VNnlator-debug-12`).
- Issue #1 (movie CPU ~60%) assigned to compat; HW decoding (`b0e0530`) dropped.
- Debug build of compat `cbe93a3`: run #13 passed (artifact `VNnlator-debug-13`).
