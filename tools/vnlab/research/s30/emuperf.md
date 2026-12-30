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

Only the first was worth a patch then. Not changed: flags at `call` (hand-written code may read a flag in the callee),
vector string searches (engine strings are short); locked instructions came later (0035, below).

## Changes

| Patch | What | Proof [tested] |
|---|---|---|
| 0032 restartable `REP MOVS`, `POP mem` | Backport of box64 e2738036. Bug in our build and stock: a backwards `rep movsb`/`movsw` that faults on a write went on with ESI 512 too far and copied wrong data. Also ours (not upstream): with `SAFEFLAGS=0`, `rep movsb` with the destination under 8 bytes ahead of the source copied wrong bytes | `movs.c`: 86 failures before, 0 after |
| 0033 vector `REP MOVS`/`STOS` for 32-bit | Upstream's 64-bit path, now also for 32-bit programs. `rep movsd` of the 640x360 blit 1,383,480 -> 183,870; 1-4 MB copy and fill loop 2,419,361 -> 924,944. Copies of 1-67 bytes: 3 % more instructions | `movs.c` (all distances -40..40, alignments, flags, faults); same checks pass on the host's x86 |
| 0034 system calls into translated code | The task's open bug. A system call whose result goes into a page with translated code failed or wrote nothing (ntdll: `QueryPerformanceCounter`, `ReadProcessMemory`; win32u: `GetKeyboardState`, `GetCursorPos`, `GetBitmapBits`, `GetDIBits`). Now the protection of the pages the arguments point into is lifted before the call; Wine's DLLs untouched | `syswrite.c`: 27 failures before, 0 after (and 0 on x86); `smcthreads.c` output: failed in every run, now passes |

The first version of 0034 (commit bd155f6) made the call again after a failure. That was wrong and is replaced: Wine has
acted before it fails to write, so `ReleaseSemaphore(sem, 1, &previous)` released twice and `VirtualProtect(..., &old)`
gave the new protection as the old one (both now in `syswrite.c`; with bd155f6 they fail). The number of arguments is
read from the `ret n` of the calling stub, so no return address on the stack is taken for a pointer. Cost: one or two
protection lookups per pointer argument on every system call; `bench.c` `syscalls` measures it on ARM (not run yet).

Still failing [source]: a Unix call writing into such a page, a win32u call whose buffer reaches code pages further in.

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
noisy (`calls` 0.80..1.27 between two rounds of one build, `vm` 0.52..1.16).

`strings` with all memory ordered, 1.13 (1.00..1.16): not from the patches. They change no code this loop uses: its
translation has the same number of ARM instructions with and without them (686,445, qemu). The times are 0.9 or 1.1 ms
in both builds (N2 `base` 1.1 / 1.1 / 0.9 ms in the three orders, `vn` 1.1 / 0.9 / 1.1), so it is how this loop falls in
one process or another, not rounding alone. The next run times it with 8 times the iterations.
The `micro` and `order_cost` output of this run is only in the job log, not in the result files; it does not depend on
WoWBox64. Phones have Cortex cores; none was measured.

**`CALLRET` stays 0.** Time against `CALLRET=0` (ms, ordered loads): `calls` V3 14.5 -> 15.9, N2 23.4 -> 19.5; `virt`
V3 27.6 -> 24.4, N2 26.7 -> 24.0; `virt` without order V3 10.3 -> 11.2. So 0-17 % on call-heavy code, in both
directions on V3 (the closer relative of a phone's big core). Against it: `CALLRET=1` runs stale code (above), and
`CALLRET=2` crashed `suspend wake` 18 of 18 times, `smcthreads span`/`mixed`/`restart` on several machines and `exc`
once. `CALLRET=1` passed every test of the run, which has none that changes code behind a return.

## ARM lab run 27 (52710637639): 0034 [tested on real ARM, 6 machines: two Neoverse V3, four N2]

**0034: ship.** `vn` = 0001-0034, `base` = 0001-0033, `CALLRET=0`.

Correctness, all six: `syswrite` 27 bad with `base`, 0 with `vn` in the three memory orders; `smcthreads` `vn` 0 failed
(20 modes, `output` included; `base` fails `output` image and alloc); `suspend` 108/108 both; `fuzz` (6 presets),
fixed-value tests, `join`, `movs`, `rep`, `exc`, `unal`, `smcret`, `seh-first`, `cpu.unaligned_threads` pass;
`faultregs` and `cpu.*` show the same known lines as `base`. No new failure.

Speed, `vn` time / `base` time per machine (N2 V3 N2 N2 V3 N2; best of 2 rounds):

| Loop | no order | loads ordered | all ordered |
|---|---|---|---|
| `syscalls` (~44,000 calls) | 1.04 1.08 1.09 1.00 1.06 1.03 = **1.05 (1.00..1.09)** | 1.00 1.04 0.98 1.01 1.02 1.03 = **1.02 (0.98..1.04)** | 1.01 1.04 0.99 0.96 1.05 1.04 = **1.03 (0.96..1.05)** |
| the other 22 loops, medians | 0.98..1.01 | 0.99..1.00 | 1.00..1.01 |

`syscalls` takes 52-72 ms: the worst case adds 5.8 ms, about 130 ns per call. Single machines outside 0.95..1.05 in the
other loops: `calls` 0.78..1.17 and `memsmall` 0.88..1.06 without order, `memlarge` 0.95..1.09 (no code of 0034 runs in
them). Against run 26 (same machine models, `vn` of then): every loop's median within 2 % except `calls` (0.95, N2 without
order), `ftol` (1.04), `vm` (0.88 N2, 1.21 V3 without order) and `strings` (0.84 N2, 1.12 V3 without order), all of them
loops that 0034 does not touch.

`strings` with 8 times the iterations: the same in `base` and `vn`, so run 26's 1.13 was not from the patches.

Locked instructions (`micro.c`, N2 / V3 ns per operation): `dmb; ldaddal; dmb` 9.5 / 10.1, `ldaddal` alone 5.3 / 5.6,
`casal` 9.7 -> 6.0.

## The gap to native left, and 0035

New `vnk.c`: the same C source built for x86 and for ARM. Executed ARM instructions under WoWBox64 (settings of
"Performance (TSO)", no memory order) divided by native [tested, qemu]:

| LZSS | plain C alpha blend | UTF-16 / Shift-JIS strings | locked counters | x87 zoom | script interpreter | virtual calls |
|---|---|---|---|---|---|---|
| 1.3 | 1.7 | 2.3 | 2.8 | 2.9 | 3.3 | 3.6 |

MMX/SSE blends and decoders are near native. Where the extra goes:

1. **Call, return, indirect jump** (27-29 % of the instructions of the interpreter and virtual call loops): a three
   level table lookup, and the return is a plain indirect branch the CPU cannot predict as a return. The only cure is
   `CALLRET`, which runs stale code: left as it is.
2. **Flags stored before a block exit** (10-18 %), also in a hot loop whose way out ends in `ret` (`cmp` = 6): needed
   with `SAFEFLAGS=1`. Changing it means reworking Box64's flag pass; not done.
3. **x87 `fistp`**: about 10 instructions run instead of 1 (rounding mode read each time, predictable branches).
4. **Locked instructions**, `dmb ish` before and after. `micro.c` on ARM: 9.5 ns per locked add, 5.3 ns without the
   barriers. **Patch 0035** removes them where the ARM atomic is a full barrier by itself (`ldaddal`, `swpal`: 32-bit
   `ADD`, `SUB imm`, `INC`, `DEC`, `XADD`, `XCHG`); `CMPXCHG` and everything done with exclusives keeps them.

**What 0035 is worth**: about 4 ns per locked add. 500,000 a second: 0.2 % of one core. Small; its risk is a wrong
thread order that no test on x86 or qemu can show. Basis [source]: in the ARM memory model an atomic with acquire and
release that writes is a full barrier (`[range([A];amo;[L])]; po` with `po; [L]`), and the Linux arm64 kernel uses bare
`ldaddal`/`swpal` as fully ordered atomics. **Ship only after `locklit.c` passes on real ARM** (next run: `base` =
0001-0034). It checks 17 locked forms as the barrier between a write and a read of two threads, and two acquire/release
cases; its control without a locked instruction shows 8,545 reorderings on the x86 PC, so the test can see one. The
same run times `vnk.c` translated and native. Under qemu with 0035 [tested]: the tests listed above pass, and `fuzz.py`
(4 presets, 2,000 seeds) differs on the same seeds with and without it (none for integer code).

## Not checked

- Anything on the phone (`CALLRET` in a game included). The gap of `vnk.c` in time, not count.
