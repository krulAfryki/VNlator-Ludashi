# Games through WoWBox64 in the lab (2026-12-25)

Setup: ARM64 Wine 11.9 under qemu-aarch64, `tools/vnlab/wowbox64/game.sh`. qemu is slow, so no speed statement.
"Old 0.4.5-vn" is the build without patch 0006 (sha256 0b166c19...). "0006" is the test build with patch 0006
(memory order through LDAPUR/STLUR, sha256 6dbcb9ca...).

## Open fault: the 0006 build does not work under qemu with an LRCPC2 CPU

- With `BOX64_DYNAREC_STRONGMEM=1` or 2 every 32-bit program tried dies at start:
  `Unhandled exception c0000005` in i386 ntdll (`lstrlenA`, a read that the program's handler should catch).
- Also with `ALIGNMENT=1`, the compat preset, `BIGBLOCK=0`, `FORWARD=0`.
- Works: `STRONGMEM=0`; `QEMU_CPU=cortex-a72` or `neoverse-n1` (no LRCPC2); the old 0.4.5-vn build with the same settings.
- Fails: `QEMU_CPU=max`, `neoverse-v1`, `cortex-a710` (all have LRCPC2).
- A second ARM64 Wine 11.9 build on the same machine (made by another lab) also failed with `STRONGMEM=1` and ran with 0.
- Runs with `+seh` tracing did not end the same way: the same fault repeated and the program hung.
- Cause not found. Not known if real hardware does this. `arm-run.sh` should be checked for a test that
  faults on a read and continues. Check on a device or ARM runner with `seh-first.exe` before 0006 goes to users:
  most phones of the last years have LRCPC2.

## Titles

All runs: preset "Performance (TSO)" as the app sends it, Japanese locale.

| Title (all ages) | Engine | 0.4.4 | old 0.4.5-vn | 0006 | native x86 | Cause |
|---|---|---|---|---|---|---|
| Midori no Uroko (freem 21737) | NScripter | story text (1) | story text (1) | not run | story text | - |
| Heiwa na Nichijou (freem 9671) | RealLive | title menu | title menu | dies at start | title menu | open fault above |
| UNLUCKY POTION (freem 16077) | YU-RIS | not run | title menu after about 140 s | not run | title menu | - |
| Shizen-Tetsugaku Quest (freem 34013) | KiriKiri Z | not run | not run | not run | not run | 64-bit exe, not a WoWBox64 case |
| Nukumori ni Shizumu (freem 34804) | Artemis | not run | not run | not run | not run | downloaded only |
| Hitoribocchi no Tentai Kansoku (freem 22390) | YU-RIS | not run | not run | not run | not run | downloaded only |

(1) Run with the older settings (`STRONGMEM=1`, no `ALIGNMENT`).

No translator fault was found in the games with 0.4.4 or old 0.4.5-vn. Story text was only reached for Midori.
No patch was made, so `bench.c` was not run.

## Other observations

- Stock 0.4.4: `seh-first.exe` and a program calling `lstrlenA` on a bad pointer 20 times hang without output.
  Old 0.4.5-vn runs both. Not narrowed down.
- `BOX64_DYNAREC=0` ends with a stack overflow on the small fault tests (old and 0006 builds).
- A run sometimes fails with "The explorer process failed to start" (black or no window). A rerun works.
