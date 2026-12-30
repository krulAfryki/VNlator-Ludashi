# Patched WoWBox64 (0.4.5-vn)

`.github/scripts/build-wowbox64.sh` builds box64 commit
`37a6acf7ad84c411861ce776d7dd145f2c53784d` (main, calls itself 0.4.5) plus the patches here.
The app offers it as **0.4.5-vn** next to the stock 0.4.4, which stays the default.

## Patches

| Patch | What it fixes | VNprobe test that fails without it |
|---|---|---|
| 0001 guard page state | A guard page hit gets registers, flags, x87 and SSE written back like an access violation | `seh.guard_in_loop` (address, SSE value) |
| 0002 Windows exception codes | Privileged instruction, INT3, INT n, divide by zero reach the program's handler and can be continued; divide-by-zero checks on | `seh.priv`, `seh.int3`, `seh.div0` |
| 0003 RDTSC shift | RDTSC runs at 2 GHz or more instead of the raw ARM timer | `cpu.rdtsc_rate` |
| 0004 banner | The log names the patched build | - |
| 0005 leave self-modified block | A block that writes into itself does not run its old translation | `cpu.selfmod_same_page` |
| 0006 LRCPC order | x86 memory order (STRONGMEM) through the CPU's ordered loads and stores (LDAPUR/STLUR) instead of barriers; an access that crosses 16 bytes is patched to the plain form | `litmus.c`, `bench.c`, `cpu.unaligned*` |
| 0007 loads only | `BOX64_DYNAREC_ORDER=1`: order loads (LDAPUR), not stores | `litmus.c`, `bench.c` |
| 0008 stop threads safely | `SuspendThread` / `TerminateThread` on a thread inside Box64 left its locks taken: the program froze for ever. A call through a bad pointer did the same | `suspend.exe gc nest term fault` |
| 0009 guest context | `GetThreadContext` of another thread gave the registers of its last system call, not the ones it runs with | `suspend.exe ctx` |
| 0010 write fault race | A legal write is no longer given to the program as an access violation when another thread changed the page's protection in between (also EXE pages, which report `PAGE_EXECUTE_WRITECOPY`) | `smcthreads.c` race, share, span, mixed |
| 0011 exception EFLAGS | HLT, CLI, STI, IN, OUT, INT, UD2 and invalid opcodes show the flags as they were (they were not computed with `SAFEFLAGS<=1`) | `faultregs.c` |
| 0012 interpreter fault context | A fault in an interpreted instruction shows that instruction and its registers, not those of the last system call. | `smcthreads.c` except |
| 0013 keep program protection | A page made read-only (or no-access) stays so when it holds code that has run: the write raises an access violation instead of being carried out. Protection changes without execute access are noticed too | `smcthreads.c` readonly, restart |
| 0014 publish after unprotect | A new block is no longer used unchecked when another thread lifted its page's protection while it was built: a thread could run its own rewritten code as it was before | `smcthreads.c` block (real ARM; in qemu with `tools/vnlab/wowbox64/smc-widen.patch`) |
| 0015 atomic fault is a write | XCHG and LOCK instructions on a no-access page report a write, as x86 does | `smcthreads.c` restart (real ARM only) |
| 0016 x87 state after a pop | A fault right after an instruction that popped the x87 stack (guard page, memory committed by the program's handler, a block that writes into itself) restored the other x87 values one register off: a sum held on the stack was lost. Only the saved fault data changes, not the generated code | `seh.guard_in_loop` |
| 0017 REP compare with count 0 | `REP CMPS`/`SCAS` with ECX=0 changed the flags with `SAFEFLAGS=1` (all presets but Stability and Compatibility; stock builds too): equal blocks compared as different (Free Pascal `CompareByte` from 58 bytes on) | `rep.c`, `delphi.pas` |
| 0018 misaligned atomic | A `LOCK` instruction across a 16 byte line raised exception `0x80000002` in the program (stock builds too); it now runs in the interpreter | `unal.exe` (`lock_*`) |
| 0019 read into translated code | `ReadFile` into a page holding translated code failed with `ERROR_NOACCESS` | `exc.c` |
| 0020 wide displacements | `pop dword [reg+disp]` with a displacement above 16380 wrote 16 KiB below (without ordered stores); far CALL/JMP address forms | `unal.exe` (`pop_m`); far calls untested |
| 0021 deferred flags state | Flags of an earlier `CMP` came back over those of a later instruction (ZF of `BSF`/`BSR`, CF of `STC`/`BT`) after a C call on a path that is normally not taken: a division that checks for zero (came with 0002), or `FSIN` (stock too). Costs nothing in loops | `join.c` |
| 0022 misaligned CMPXCHG flags | A misaligned `LOCK CMPXCHG` in the interpreter set SF, OF and CF from a 64-bit comparison | `join.c` |
| 0023 exact FPREM | `FPREM`/`FPREM1` wrong for large quotients, ties and the quotient bits | `fpu.c prem` |
| 0024, 0025 locked forms | Misaligned 16-bit `LOCK` crashed; `LOCK BTS/BTR/BTC [mem],imm` with imm >= 32 moved the address | `lock16.c` |
| 0026 int64 through the FPU | `FILD`/`FISTP` of 64 bits lost bits when one half was interpreted or ended a block; a stale field made a later `FISTP` store an old value | `fpu.c ext` |
| 0027 moffs with a segment | `mov eax, fs:[offset]` above 255 read the wrong address (ordered loads, 9 bit offset) | `fsmoffs.c` |
| 0028 native flags at a join | Flags wrong at a loop head that may keep them (`shl x,cl` with CL = 0) | `joinflags.c` |
| 0029 x87 across divide error | A handled division by zero emptied the FPU stack | `faultfpu.c` |
| 0030 walk while others translate | An exception while other threads translate could leave the fault handler walking changed block marks for ever. The handler may now wait for a lock, so `GetThreadContext` reads a thread in it from the ARM registers of the exception (without that, `suspend.exe` showed stale registers) | `smcthreads.c` except; `suspend.c` gc, nest |
| 0031 x87 across a fault at a fresh start | A handled fault at a jump, a call, the instruction after a call or the last one before code that is already translated pushed the x87 values a second time: a value was lost, another appeared twice (stock too; upstream bug) | `faultfpu.c` (`written`) |
| 0032 restartable REP MOVS, POP mem | A backwards `REP MOVSB`/`MOVSW` that faulted on a write (lazily committed or protected memory, a block writing into its own code) went on with ESI 512 bytes too far (stock too; backport of box64 e2738036). With `SAFEFLAGS=0`, `REP MOVSB` with the destination just ahead of the source (LZ77 run copy) copied wrong bytes (stock too, not upstream) | `movs.c` |
| 0033 vector REP MOVS/STOS for 32-bit | Speed only: 32-bit programs copied and filled one element per loop, now 32 bytes (the path 64-bit code already had). ARM instructions executed for `bench.c` memcpy/memset of 1-4 MB: 2.4 M -> 0.9 M, the 640x360 blit's `rep movsd` 1.38 M -> 0.18 M. Real ARM (run 26, V3 and N2): 1-4 MB copy/fill 2.3-2.8x faster, the blit loop 1.2-1.4x, copies of 1-67 bytes 0-14 % slower (about 2 ns each) without memory order, equal with it | `movs.c` (correctness), `bench.c` |
| 0034 system calls into translated code | A system call that writes its result into a page holding code that has run (`QueryPerformanceCounter`, `ReadProcessMemory`, `GetKeyboardState`, `GetBitmapBits`: packed programs with code and data in one section) failed with an access violation, or wrote nothing (stock too). The protection of the code pages the arguments point into is lifted before the call (the stub's `ret n` says how many arguments there are): a call that failed only at writing has already acted, so making it again would release a semaphore twice. Real ARM (run 27, 6 machines): `syswrite.c` 27 failures -> 0; a loop of system calls 0-9 % slower (median 1-5 %), other speed loops unchanged | `syswrite.c`, `smcthreads.c` output |
| 0036 no pause at the end of a process with one thread | Speed only: every process waited 50 ms when it ended (0008 waits for the other threads to be gone), also with no other thread. Start of a hello program on real ARM (N2): 103 ms, stock 0.4.4 50 ms, FEXCore 56 ms. Launchers and helper programs pay it each time | FEX lab (`start-ms`), `suspend.c` |
| 0037 one rounding for x87 to integer | Speed only: `FISTP` with rounding toward zero (every `(int)` cast of old compilers) rounds with one instruction instead of two after three branches. Image zoom loop 25 % faster, conversion loops 7-14 % (one `_ftol` loop 5 % slower), same results in all tests (`tools/vnlab/research/s30/fexbox.md`). |
| 0038 win32u writes into translated code | What 0034 left: `GetClassNameW`/`RealGetWindowClassW` and `GetIconInfoExW` write through a pointer inside a structure, `GetBitmapBits` can be longer than a page. With the target in a page holding code that has run they failed, and after `GetIconInfoExW` the user lock stayed held: the program ended at its next message call. Tested with `syswrite.c` under qemu (not yet on real ARM). Still failing: a read that completes later (overlapped `ReadFile` on a pipe or socket) after the page's code ran again; long buffers of other win32u calls; unix calls of DLLs | `syswrite.c` |

## Threads that stop each other (0008, 0009)

Seen on a phone with a Unity 4.5 game (Mono): every 60 s `RtlpWaitForCriticalSection ... wait timed out` on two critical
sections inside `wowbox64.dll` (RVA 0x7210F0 `mutex_prot`, 0x47D1E8 `mutex_dyndump` of the 0.4.5-vn of that time), both
"blocked by" the main thread, 3 % CPU. Mono's collector stops every thread, reads its registers, and has code translated
while they stand. `tools/vnlab/wowbox64/suspend.c` does the same and froze the old build in every run.

- A thread is never left stopped while it owns a Box64 lock: `NtSuspendThread` of the program (its number is read from
  the 32-bit ntdll) closes a gate for the target, waits until it has no lock, stops it, waits until it really stands
  (`NtGetContextThread`) and looks again. Wine's `wow64.dll` and `ntdll.dll` are not changed.
- Box64's locks are its own (`box_mutex.h`): a critical section is handed to a waiting thread, which may be the stopped
  one. Its heap is its own too, so translating never waits for a stopped thread in the process heap.
- A thread has one alert, and the program's `WaitOnAddress`, SRW locks, condition variables and critical sections sleep
  on it (32-bit `ntdll`), like a wait for a Box64 lock. Translation comes between their queueing and their sleep, so a
  wait here can take a wake-up meant for the program, which then waits for ever. Once the lock is taken the alert is
  posted again; the program may see a wake-up too many, which all of these waits allow. Stock Box64 loses it the same way
  (its critical sections sleep on the alert too).
- `GetThreadContext` reads ARM registers in translated code and Box64's state in its C code; where the two are in
  motion, the thread runs on for a moment first.
- An access violation while Box64 reads code to translate releases the lock and reaches the program.
- **Not covered**: a thread stopped by another process (a debugger) or by `NtSuspendProcess`; `SetThreadContext` on a
  thread in translated code is still ignored; XMM and x87 registers in `GetThreadContext` are as before; a thread stopped
  between the two halves of an emulated `xchg`/`lock` pair shows its scratch values.

Tested under qemu 10 on x86 with ARM64 Wine 11.9 (`suspend.sh`; every mode also passes on x86 Wine):

| `suspend.exe` mode | stock 0.4.4 and 0.4.5-vn before 0008 | with 0008 | with 0008 + 0009 |
|---|---|---|---|
| gc, nest, fault, term | DEADLOCK | pass (gc, nest: registers stale) | pass |
| ctx (registers of a stopped thread) | every look stale | every look stale | pass |
| wake (the program's own waits) | a pair waits for ever (3 of 3) | the same, also with 0009 (3 of 3) | pass with the alert given back (8 of 8) |

15 runs of all modes and 30 more of `term`, 20 s each, all passed (before `wake` was added); 3 runs of all six
modes passed with the alert given back. VNprobe `seh.*`/`cpu.*` (31) give the same results as
the build before, with default settings and with the app's preset. No measurable change in the time to translate new
code or to rewrite code. **Not tried**: real ARM hardware (the ARM lab runs `suspend.exe` once it is pushed) and the game.

## Patches of 0.4.4-vn that upstream made unnecessary

| Old patch | Upstream now |
|---|---|
| only retry DynaRec write faults | retries only protected DynaRec or writable pages (3266f6c4) and publishes guest state on faults (a489cfe7). `seh.write_fault`, `seh.read_fault`, `seh.commit_on_write`, `seh.badptr`, `seh.unwind_deep` pass unpatched |
| restore preloaded XMM registers | preloaded registers are no longer skipped on loop back edges (fb0b267f, a46caf3b). `seh.commit_on_write` passes unpatched |

## Settings that reach the DLL

WoWBox64 up to 0.4.4 does not terminate the values it reads from the environment, so most
preset values were silently dropped (upstream fixed it in 8851be92). The app ends every
`BOX64_` number with a dot, which both old and new builds read correctly
(`box64/WowBox64Env.java`).

## If a game still misbehaves with threads (hangs, locks with no owner)

Real ARM hardware (GitHub ARM runners, workflow "ARM lab", runs on pushes to `experimental`, 16 machines, 2026-12-25). Times in ms, lower is
faster; the last column is how many rounds of a message between two threads arrived in the wrong order (average).

| Neoverse N2 (13 machines) | blit | unpack | ftol | interpreter | wrong order |
|---|---|---|---|---|---|
| 0.4.4, STRONGMEM=0 | 12.2 | 10.4 | 25.8 | 6.1 | 32 % |
| 0.4.4, STRONGMEM=1 (barriers) | 28.6 | 27.5 | 27.9 | 9.8 | 5 % |
| 0.4.5-vn, STRONGMEM=0 | 12.4 | 10.4 | 4.2 | 6.1 | 28 % |
| 0.4.5-vn, STRONGMEM=1, ORDER=1 (loads) | 12.6 | 10.4 | 4.2 | 5.8 | 0.04 % |
| 0.4.5-vn, STRONGMEM=1 (all) | 13.3 | 10.4 | 9.3 | 7.7 | 0 |

| Neoverse V3 (part 0xd84, 3 machines) | blit | unpack | ftol | interpreter | wrong order |
|---|---|---|---|---|---|
| 0.4.4, STRONGMEM=0 | 9.1 | 7.2 | 27.7 | 5.0 | 63 % |
| 0.4.4, STRONGMEM=1 (barriers) | 29.9 | 29.3 | 30.6 | 10.3 | 8 % |
| 0.4.5-vn, STRONGMEM=0 | 9.1 | 7.3 | 3.0 | 5.0 | 68 % |
| 0.4.5-vn, STRONGMEM=1, ORDER=1 (loads) | 9.3 | 7.4 | 5.1 | 10.9 | 9 % |
| 0.4.5-vn, STRONGMEM=1 (all) | 49.8 | 59.8 | 20.4 | 16.8 | 0 |

**It depends on the CPU**: on V3 an ordered load waits for all earlier ordered stores. So the app times plain copies, copies
with ordered loads and fully ordered copies on the phone's own cores (`MemoryOrder.java`, `winlator/memory_order_cost.c`,
some ms once per app start). "Performance (TSO)" on 0.4.5-vn gets full order where it takes at most twice as long, else
ordered loads (`WowBox64Env.preset`); other versions run it without order. The log says which: `[vndebug] x86 memory order:`
and `memoryOrder=` in the perf log's `config:`. Presets Stability and Compatibility always order everything.

Tried and dropped: ordering only stores (9-23 % wrong, slower than loads), ordered loads with barriers for stores (no
faults, copies 2.5-4 times slower). Locked instructions were right in every mode, version and machine.
qemu 8.2 executes STLUR wrongly, every program dies at start there (`tools/vnlab/wowbox64/README.md`).

Cost of the other settings (V3, ms): `FASTROUND=0` x87 math 10.5 -> 99 (fixes `cpu.cvt`, `x87_tbyte`,
`x87_round_arith`), `FASTNAN=0` x87 10.5 -> 62 and SSE 10.3 -> 41 (fixes no test), `CALLRET=1/2` calls 14.5 -> 15.7
(N2, run 26: 23 -> 19.5) and it runs old code after a program changed it (`smcret.c`),
`X87DOUBLE=2` free but breaks `cpu.x87_float`, `SAFEFLAGS=0` no gain and breaks `cpu.flags_call`, `cpu.rep_overlap`,
`SAFEFLAGS=2`, `BIGBLOCK=2`, `FORWARD=1024` no difference. So the Performance presets stay as they are.

Next steps, each
slower, as environment variables of the shortcut:

1. `BOX64_DYNAREC_STRONGMEM=2`, then `3` (both builds); `4` copies full x86 ordering (0.4.5-vn only).
2. On 0.4.4 and before: `BOX64_DYNAREC_WEAKBARRIER=0` (stronger barriers; the variable is gone in 0.4.5).
3. FEXCore.

## Still wrong in every build (rare)

- A Unix call that writes into such a page from the Unix side still fails, and a graphics or window call whose buffer is
  longer than a page and reaches code further in (0034).
- x87, met only by broken or unusual code: unmasked FPU exceptions are mostly not raised (a Delphi `try`/`except` on
  `EZeroDivide` of floats does not fire); stack overflow and underflow are not emulated; `FNSAVE`'s tag word is
  rotated; an 80-bit value or a 64-bit integer can lose its low bit on the way through `FXCH`.
- A read-modify-write that faults on unmapped memory reports a read access violation (x86: write).
- With `FASTNAN=1`/`FASTROUND=1` float results differ in NaN sign and payload, signed zero, rounding and integer
  conversion of NaN (`0x7fffffff`). In the strict presets `fuzz.py` groups 5 and 33 also differ (below).
- With `SAFEFLAGS=1` a shift or rotate by CL=0 (or an immediate 32) changes flags that x86 keeps. Compiled code cannot
  rely on them, since the count is not known in advance; `SAFEFLAGS=2` is right.
- Divide by zero may show flags of a later state than x86; with `SAFEFLAGS=2` a faulting `add [mem]` shows the new flags
  (`faultregs.c`).
- The context a program's handler sees after a fault has the x87 stack top and tags empty (`FloatSave.StatusWord`,
  `TagWord`); the values are restored correctly when it continues.
- `cpu.cvt`, `cpu.x87_tbyte` with `FASTROUND=1` (Performance presets): an out-of-range float to
  integer conversion saturates instead of giving `0x80000000`, and an 80-bit value kept over a
  jump loses precision. `FASTROUND=0` fixes both and costs a lot of x87 speed.
- `cpu.x87_float24`: with 24-bit FPU precision (what Direct3D 9 sets) the result is computed in double
  (`X87DOUBLE=1`), in every preset: more precise than a PC, so a loop that would never end there ends here.
  `X87DOUBLE=2` passes this test but computes in float at 53/64 bit too (`cpu.x87_float` fails), so it is no option.
- `cpu.x87_round_arith` with `FASTROUND=1`: float results ignore the rounding mode (integer conversions by FIST obey it).

Tests are in `tools/vnprobe/cpu_tests.cpp` and `cpu_x87_tests.cpp`, the speed loops in
`tools/vnlab/wowbox64/bench.c`.
