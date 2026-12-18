# Softpal (Chinkamo Twins! trial) input diagnosis, 2026-12-18

**Verdict: lab input artifact, not a Wine bug (confidence ~95%).**

Evidence:
- `results/softpal2-20261218-223555` (en_US): move, 1 s hover, `press` (down 250 ms, up) on New Game → screen changes 99.5% (fade into the first scene); a further run shows the full scene.
- `results/softpal2-20261218-223705` (ja_JP): same with `press`; hover, New Game, then two more presses advance the text. Japanese text renders correctly (`shots/t0034-text.png`, real fonts via IPA substitutes).
- Control, `results/…` run after 223705 (en_US, two instantaneous `xdotool click`s on New Game): screen 0% changed, game ignores them.
- After changing run.sh (click = move, 0.3 s hover, 150 ms hold; key = 120 ms hold): `click 230 346` + `key Return` x2 advance the game.
- The earlier +message trace showed the messages arrived at DefWindowProc: the engine polls button state per frame (PAL.dll), so a <1 ms down/up is never observed. No Wine message/focus defect: no window manager is needed; the Wine desktop is activated on its own.
- The "ja never highlights" observation was the same cause (hover needs the pointer to rest for a frame; previously click moved and fired in one go). With `move`+sleep hover works in ja as well (`223705/shots/t0022-hover.png` vs after).
- 175% CPU at the title is the engine's normal behaviour (17 threads), not a stall.

Not investigated (no longer needed): thread stacks, timers, GetAsyncKeyState. Two SEH access violations in ntdll remain unexplained but harmless (game proceeds). Not tested: movies (trial has none reached), audio (null sink).

Files changed: `tools/vnlab/run.sh` (click/press/dblclick/key now human-like, new `clickfast`), `tools/vnlab/README.md` (input timing note). No Wine patches. Nothing committed.

Recommendation: re-run the Siglus 'first click did nothing', BGI 'ignored input ~30 s' and Artemis 'fast clicks lost' trials with the new run.sh; expect most to disappear (BGI's 30 s possibly a separate cause).
