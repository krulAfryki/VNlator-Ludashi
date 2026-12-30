# FEXCore or WoWBox64 for 32-bit games

The app ships FEXCore **2611** (`libwow64fex.dll`) next to WoWBox64. New containers use WoWBox64 **0.4.4** with
"Performance (TSO)"; the FEX preset of a new container is Intermediate. Claims: [arm] GitHub ARM64 run of 2026-12-30
(4 speed machines, all Neoverse-N2; every correctness test twice), [tested] here (qemu), [source] code read.

Lab: `tools/vnlab/fexbox`, workflow `fexbox-lab.yml`: upstream ARM64 Wine 11.9, the same 32-bit programs, the variables
the app sends (`env.sh`). "vn" = WoWBox64 0.4.5-vn with patches 0001-0034.

## Speed [arm]

Time / native time on the same machine, lower is better (`vnk.c`: loops of VN engines; `x87k.c`: float code of compilers
of the time).

| | FEX Compatibility | FEX Intermediate | FEX Performance | vn, no order | vn, loads+stores | 0.4.4 (default) |
|---|---|---|---|---|---|---|
| script interpreter | 2.18 | 2.17 | 2.16 | 2.07 | 2.21 | 2.11 |
| virtual calls | 2.93 | 2.95 | 2.92 | 3.38 | 3.42 | 3.51 |
| strings | 1.55 | 1.62 | 1.55 | 1.82 | 1.96 | 1.87 |
| alpha blend | 1.21 | 1.21 | 1.18 | 1.58 | 2.01 | 1.50 |
| LZSS | 1.24 | 1.24 | 1.24 | 1.46 | 1.46 | 1.46 |
| locked counters | 1.02 | 1.02 | 1.01 | 2.09 | 2.08 | 2.12 |
| zoom (x87 per pixel) | **97.6** | **25.1** | **25.1** | 5.52 | 10.3 | 24.6 |
| `_ftol` (MSVC 6, Delphi) | **77.5** | **29.1** | **29.1** | 5.06 | 5.77 | 31.4 |
| `fistp`, truncating | 80 | 2.20 | 2.20 | 2.64 | 2.64 | 21.0 |
| `fild`, `fmul`, `fstp` | 77 | 2.05 | 2.05 | 1.82 | 1.82 | 1.82 |
| `fld fmul fadd fstp` | 82 | 1.65 | 1.65 | 1.44 | 1.44 | 1.44 |
| float sum in ST | 45 | 3.52 | 3.52 | 1.00 | 1.00 | 1.02 |

FEX Stability is Compatibility without multiblock: virtual calls 8.1, interpreter 4.5. `bench.c`, FEX Intermediate
against vn: x87 2.5x the time, ftol 5.7x, string instructions 4.3x, unaligned access 14x (0.84x with TSO off);
calls 0.61x, large copies 0.52x, locks 0.52x.

| Per process | FEX Intermediate | vn | 0.4.4 |
|---|---|---|---|
| start of a hello program | 56 ms | 103 ms (see 0036) | 50 ms |
| 1 MB of code never run before | 120 ms | 95 ms | 89 ms |
| peak memory: hello / after that code | 14 / 20 MB | 28 / 42 MB | 27 / 42 MB |

## Correctness failures, per setting [arm] (same result in both runs unless said)

- **vn, all three orderings (9)**: `cpu.x87_float24`, `cpu.x87_tbyte`, `cpu.cvt`, `faultregs` (1 line: flags at a divide
  by zero), random programs against the PC: k8-g27 32 of 1000, k8-g4 218, k8-g32 407, k15-g4 51, k15-g32 168. (The
  table of that run lists 10: `suspend` passed, the lab script misread its information lines; fixed.)
- **FEX Stability, Compatibility, custom (13)**: `seh.div0`, `seh.guard_in_loop`, `seh.fault_in_x87_copy`,
  `faultregs` (5 lines), `smcthreads` (11-13), `exc`, `syswrite` (27), `movs`, `suspend`, `fpu` (20 of 458 lines),
  `faultfpu` (11 of 21), k8-g32 221 of 1000, k15-g32 19 (Stability: in 1 of 2 runs).
- **FEX Intermediate, Performance (21)**: those, and from reduced x87 precision: `cpu.x87_float24`, `cpu.x87_int`
  (16-bit FIST of 40000 gives -25536), `cpu.x87_move`, `cpu.x87_tbyte`, **`cpu.fild_copy` (508 of 512 64-bit values
  changed by a FILD/FISTP copy)**, `fist` (72 of 128 lines), k8-g4 582, k15-g4 554; `fpu` 135 of 458.
- **FEX Extreme (24)**: those, and `cpu.smc`, `cpu.selfmod_same_page`, `smcret` (SMC checks off runs stale code).
- **stock 0.4.4 (36)**: `cpu.x87_float24`, `cpu.x87_tbyte`, `cpu.cvt`, `cpu.selfmod_same_page`, `seh.` unwind_deep,
  write_fault, read_fault, commit_on_write, priv, int3, div0, illegal, single_step, guard_in_loop, fault_in_x87_copy,
  badptr; `seh-first`, `faultregs`, `smcthreads`, `exc`, `syswrite`, `rep`, `movs`, `unal`, `join`, `suspend`, `fpu`,
  `lock16`, `fsmoffs`, `faultfpu`, six random groups (k8/k15 x g4/g27/g32).

**Not to be counted against FEX without this note.** The lab's Wine is upstream; the app's runtime has its own `ntdll`
and `wow64` (FEX changes, `research/night/unix.md`).
- `suspend` is a lab artefact [tested, imports and exports]: `libwow64fex.dll` imports `ntdll.RtlWow64SuspendThread`;
  the app's `ntdll.dll` exports it, the lab's does not. (`smcthreads` suspends threads only to report a hang.)
- `exc`, `movs`, `syswrite`, `smcthreads`, `seh.*` may differ with the app's `wow64` (`syscall.c`, `virtual.c`
  changed). Both ask the emulator for the same `BTCpu*` functions [tested, names]; what differs inside was not compared.
- The fault, string, self-modifying, thread and system call tests were written while fixing Box64 bugs. Their expected
  results are a PC's, but nobody searched FEX's weak spots the same way.

## What it means for VNs

- Old engines do float maths through x87 and `_ftol`. FEX is either exact and 25-100x slower than native there
  (Stability, Compatibility), or fast in plain arithmetic and wrong for 64-bit FILD/FISTP copies and 16-bit FIST
  (Intermediate, the default, and Performance), with `_ftol` still at 29x. 0.4.5-vn is exact in these cases at 1-6x.
- FEX is 15-25 % faster in integer loops and calls, uses half the memory per process and starts a process sooner than
  0.4.5-vn did before 0036.
- **Recommendation: 0.4.5-vn (with 0036) as the default for 32-bit games, FEXCore as the second choice** that start help
  offers. It beats stock 0.4.4 (today's default) on failures (9 against 36) and x87 speed, equal or close elsewhere.
  No default changed here; the owner decides.
- Limits: Neoverse-N2 server cores only (no V3 among the speed machines this time), no phone, no GPU, no DXVK, no game.
  The price of ordered loads and stores differs much between CPUs. FEX's optional Android libraries were not used.

## Why FEX is faster in integer loops [tested listing, qemu; not patched]

- Virtual calls: every return and indirect jump walks Box64's three-level table (27-29 % of the instructions,
  `emuperf.md`); the cure is `CALLRET`, which runs stale code: closed.
- Blend, strings, LZSS: the compare at the bottom of a loop stores the flags for later (`SAFEFLAGS=1`, since the code
  after the loop returns): 6 ARM instructions with 4 stores for one `cmp`, about 5 of 37 per pixel in the blend loop.
  Moving the stores to the loop's exit is not a small change. The second run has `vn-sf0` (`SAFEFLAGS=0`) to say what
  they cost.

## Start of a process: 0036 [tested; ARM number from the second run]

0.4.5-vn took 103 ms for a hello program, 0.4.4 50 ms. Cause: ours. Patch 0008 waits 50 ms after
`NtTerminateProcess(0)` for the other threads to be gone, at the end of **every** process, also with no other thread.
`wowbox64-patches/0036` asks first and does not wait then (locks are still given back). With other threads nothing
changes. qemu: `hello.exe` 1.12 -> 0.97 s, the same as box64 main without patches.

## x87: rounding for FISTP

Box64's `fistp` reads the control word, takes three branches, rounds with `FRINTZ` and again with `FRINT32Z`/`64Z`.
`FLDCW` is only a store (no FPCR access). [arm] First trial patch: zoom 5.52 -> 4.10, truncating `fistp` 2.64 -> 2.20,
but `_ftol` 5.06 -> 5.34 and rounding `fistp` 1.85 -> 2.02 (two more instructions in that path). `x87seq.c`: the
conversion as emitted 0.96 ms, testing truncation first 0.59, without the dispatch 0.76, one instruction 0.44.

The trial patch now in `wowbox64/trial/x87-truncate-first.patch` tests bit by bit: toward zero 5 instructions and one
taken branch (7 and 3 before), the other modes as many instructions as before. A mode "known in the block" does not
exist: compilers compute the control word at run time. [tested] `fist.c` 128 of 128 lines as the PC, x87 random tests
(2 x 1000) and `cpu.x87*`/`cvt` identical to the published build. Speed: second run (`vn-x87` against `vn-none`). Publish
it (as 0037) only if zoom stays faster and `_ftol` and rounding are not slower.

## Also fixed

The custom FEX preset editor started `FEX_DISABLEL2CACHE` and `FEX_DYNAMICL1CACHE` at 0; FEX-2611's own default is 1
[source] (`tests/test_fex_env_defaults.py`). FEX's variables do arrive [tested]. WoWBox64 0035 (locked instructions):
correct on real ARM, not published (0.2 % of a core), kept in `wowbox64/trial/`.

## Second run (workflow run 2, four Neoverse-N2)

- `0036`: start of hello.exe 103 -> 51 ms (stock 48, FEX 56); `suspend` and all other tests as before (9 of 60 fail, the known ones).
- x87 truncation, second variant, published as `0037`: zoom 5.52 -> 4.11 times native, `trunc` 2.56 -> 2.20, bench `ftol` -11 %, `x87` -7 %; only the `_ftol` loop of x87k.c is
  5 % slower (5.06 -> 5.32); rounding modes other than truncation unchanged. Same 60 test results and the same random-program lines as without it.
- `SAFEFLAGS=0`: script interpreter 2.10 -> 1.43, blend 1.58 -> 1.26, the rest within 10 %. Not used: it drops flags a later block may read.
