# emuperf: WoWBox64 speed and the system-call bug (30 December 2026)

Base: box64 37a6acf7 + patches 0001-0031. Labels: [tested] run here, [source] read in code, [guess].
Counts are ARM64 instructions executed under qemu for one pass of a loop in `tools/vnlab/wowbox64/bench.c`; qemu says
nothing about time.

## Where translated code spends instructions [tested]

| Code | ARM per x86 | Comment |
|---|---|---|
| `rep movsd` / `rep stosd` | 6 / 3 per dword | 32-bit code never used the vector path. Fixed (0033) |
| MMX and SSE2 blends, SSE float mixing, `movdqu` copies (Wine's `memcpy`) | about 1 (memory float ops 4) | fine |
| `call` / `ret` with `CALLRET=0` | 8 | jump table. `CALLRET=1/2`: see "ARM lab" |
| indirect `jmp` through a table (interpreters) | 11 | jump table |
| `cmp` before a branch that leaves the block | 7-10, plus 6 for the branch | flags are stored for the next block |
| `inc`/`dec` right before `call`/`ret` | 18 | all flags, PF and AF too: `SAFEFLAGS=1` keeps them across calls |
| `lock cmpxchg` / `add` / `inc`, `xadd` / `xchg` | 30 / 23 / 16 / 13-16 | two `DMB ISH` each |
| x87 `fistp` | 15 (about 10 run) | reads the rounding mode of the control word |
| `idiv` | 54 emitted, 11 run | fine |
| `repne scasb` / `repe cmpsb` | 5 / 6 per byte | loops of one byte |

Only the first was worth a patch. Not changed, on purpose: flags at `call` (hand-written code may read a flag in the
callee, the gain is some instructions per call site), barriers around locked instructions (x86 order is at stake and the
gain cannot be measured here), vector string searches (engine strings are short).

## Changes

| Patch | What | Proof [tested] |
|---|---|---|
| 0032 restartable `REP MOVS`, `POP mem` | Backport of box64 e2738036. Bug in our build and stock: a backwards `rep movsb`/`movsw` that faults on a write went on with ESI 512 too far and copied wrong data. Also ours (not upstream): with `SAFEFLAGS=0`, `rep movsb` with the destination under 8 bytes ahead of the source copied wrong bytes | `movs.c`: 86 failures before, 0 after |
| 0033 vector `REP MOVS`/`STOS` for 32-bit | Upstream's 64-bit path, now also for 32-bit programs. `rep movsd` of the 640x360 blit 1,383,480 -> 183,870; 1-4 MB copy and fill loop 2,419,361 -> 924,944. Copies of 1-67 bytes: 3 % more instructions | `movs.c` (all distances -40..40, alignments, flags, faults); same checks pass on the host's x86 |
| 0034 system calls into translated code | The task's open bug. `QueryPerformanceCounter`, `ReadProcessMemory` and other ntdll calls failed when the result went into a page with translated code. Now the call is made again after lifting the protection; no cost unless a call fails; Wine's DLLs untouched | `syswrite.c`: 9 failures before, 0 after; `smcthreads.c` output: failed in every run, now passes (before, it was listed as expected) |

The first version of 0034 retried only when it found a protected page: with four threads it still failed, because
another thread had lifted the protection first. It retries for ntdll's calls only, and not after calls that replace the
context (`NtContinue` returns the restored EAX).

Still failing after 0034 [source]: a win32u or Unix call writing into such a page from the Unix side.

## Checks with 0032-0034 under qemu 10 [tested]

`movs rep exc syswrite unal fpu lock16 fsmoffs joinflags faultfpu join seh-first smcthreads(all modes) suspend(all
modes)`: pass. VNprobe `cpu.*`: only the known `cpu.cvt`, `x87_float24`, `x87_tbyte`, `x87_round_arith`. `faultregs`:
the one known divide line, same as without the patches. `fuzz.py` strings, presets tso and stab, 10,000 seeds each: 0
differ (with 0032 and 0033).

## CALLRET is broken with changing code [tested, qemu, with and without the new patches]

`smcret.c` (passes on x86): a function rewrites an instruction of its caller and returns. `CALLRET=0`: right.
`CALLRET=1`: the caller runs the **old** instruction, without any message. `CALLRET=2`: illegal instruction. `CALLRET=2`
also crashes `suspend.c wake` in 20 of 20 runs (the return points of a stale block are marked with an undefined
instruction that only Box64's Linux signal handler knows [source]); `CALLRET=1` passed it 16 of 16. All other checks
above pass with 1 and 2. The app sends 0 for its own presets, keep it so whatever run 26 says about speed; a custom
preset can still send 1 (`box64_env_vars.json`).

## ARM lab run 26 (52668042641): verdict [tested on real ARM, 6 machines: one Neoverse V3, five N2]

**0032 and 0033: ready to ship.** Commit bb97c1d; `vn` = 0001-0033, `base` = 0001-0031, `CALLRET=0`.

Correctness, all six machines: `movs` 0 bad with `vn` in the three memory orders (base: 86 bad, the bug); `rep`, `exc`,
`unal`, `fuzz` (6 presets), fixed-value tests (180/180), `join`, `suspend` (108/108), `smcthreads` (all modes but
`output`, which 0034 fixes) pass; `faultregs` and `cpu.*` show the same known lines as base.

Speed of `bench.c` (`vn` time / `base` time per machine, best of 2 rounds; median, min..max; below 1 is faster):

| Loop | no order | loads ordered | all ordered |
|---|---|---|---|
| copy and fill of 1-4 MB (`memlarge`) | 0.43 (0.36..0.44) | 0.43 (0.38..0.44) | 0.43 (0.36..0.44) |
| blit with `rep movsd` rows (`blit`) | 0.80 (0.72..0.80) | 0.83 (0.75..0.83) | 0.82 (0.81..0.95) |
| copies and fills of 1-67 bytes (`memsmall`) | **1.14 (1.00..1.14)** | 1.00 (1.00..1.03) | 1.00 (1.00..1.00) |
| the other 16 loops | median 0.99..1.01 | 0.82..1.01 | 0.99..1.16 |

The one real slowdown is `memsmall` without memory order: +0.3 ms on 2.2 ms for 640,000 `rep` instructions, about 2 ns
per copy of a few bytes. The other rows are not moved by these patches (their code is not used there); single values are
noisy (`calls` 0.80..1.27 between two rounds of one build, `vm` 0.52..1.16, `strings` is near the timer's 0.1 ms).
The `micro` and `order_cost` output of this run is only in the job log, not in the result files; it does not depend on
WoWBox64. Phones have Cortex cores; none was measured.

**`CALLRET` stays 0.** Time against `CALLRET=0` (ms, ordered loads): `calls` V3 14.5 -> 15.9, N2 23.4 -> 19.5; `virt`
V3 27.6 -> 24.4, N2 26.7 -> 24.0; `virt` without order V3 10.3 -> 11.2. So 0-17 % on call-heavy code, in both
directions on V3 (the closer relative of a phone's big core). Against it: `CALLRET=1` runs stale code (above), and
`CALLRET=2` crashed `suspend wake` 18 of 18 times, `smcthreads span`/`mixed`/`restart` on several machines and `exc`
once. `CALLRET=1` passed every test of the run, which has none that changes code behind a return.

## Not checked

- Anything on the phone.
- 0034 on real ARM (it came after run 26; no change to translated code).
- `CALLRET=1/2` in a game.
