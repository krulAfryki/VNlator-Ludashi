# WoWBox64 lab (no ARM hardware)

- `game.sh`: a whole game on a chosen `wowbox64.dll`, with windows, scripted input and screenshots
  (it uses `../run.sh`). Needs the ARM64 Wine of `build-wine-a64.sh`.
- `build-wine-a64.sh`: that Wine (11.9, aarch64 unix side with X11, fonts, OpenGL on llvmpipe, sound;
  i386 DLLs are the lab's patched ones). Arm64 libraries go into its own folder, not into the host.
  No GStreamer and no Vulkan: movies do not play and there is no DXVK.
- `run.sh`: VNprobe `seh.*`/`cpu.*` on any number of `wowbox64.dll` builds, one process per test,
  under qemu-aarch64 with a partial ARM64 + i386 Wine 11.9 build (ntdll, wow64, kernel32,
  kernelbase, msvcrt and the server are enough). `wineboot` errors on start are harmless.
- `qemu-write-fault.patch`: **needed in that Wine** (`dlls/ntdll/unix/signal_arm64.c`). qemu-user
  gives no fault status, so Wine sees every write fault as a read and self-modifying code tests
  fail on every build.
- **qemu 8.2 (Ubuntu 24.04) is wrong for builds with patch 0006**: STLUR with a negative offset writes to a wrong address, every
  program dies at start. `ldapur-check.c` tells; qemu 10 is right: `QEMU_A64=/path/to/qemu-aarch64` for `run.sh` and `game.sh`.
- `suspend.c` / `suspend.sh`: threads that stop each other (patches 0008, 0009), modes `gc nest ctx fault term wake`, each in a
  child that a parent watches (DEADLOCK after 20 s without progress). `MODES`, `RUNS`, `SECONDS_PER_MODE`. Every mode
  passes under the host's x86 Wine. Wine needs the `qemu-write-fault.patch` here too. About 1 start of a 32-bit process in
  300 ends at once with exit code 1 under qemu, with and without 0008/0009: a mode then says `cannot start, error 731`.
- `smcthreads.c` / `smcthreads.sh`: threads that run and rewrite the same code pages, and exceptions in just-written
  code. `MODES`, `SECONDS_PER_MODE`, `SMC_THREADS` (8, up to 32). Passes under x86 Wine.
  Mode `block` found patch 0014's bug on real ARM only; `smc-widen.patch` (test builds only) widens that gap so that
  it shows under qemu too. `ONLY=block arm-run.sh ...` runs just this mode (`BLOCK_SECONDS`, `RUNS`).
  `arm-run.sh` prints free memory per phase and ends the Windows processes below 1 GB free (`LOW MEMORY`).
- `rep.c`, `movs.c`, `exc.c`, `syswrite.c`, `smcret.c` (fails with `CALLRET` 1 and 2), `locklit.c`, `unal/` (patches 0017-0020, 0032-0034 and the trials; `ONLY=tso arm-run.sh ...` runs just these): flags of `REP CMPS`/`SCAS`
  with a count of 0; Delphi-like frame handlers, window thunks and system calls writing into code pages; every memory
  operand form around 16 byte lines against the same instruction on an aligned address (`unal/gen.py` writes the source,
  `unal.exe first last` runs a range). `delphi.pas` is the Free Pascal program that found 0017 (not built by CI).
  All pass under x86 Wine. LRCPC paths run only when the registry has the CPU's `CP 4031` value (`arm-run.sh` writes it,
  `run.sh` does not).
- `faultregs.c`: registers and flags an exception shows. Passes under x86 Wine.
- **qemu's SVE must be off** (`QEMU_CPU=max,sve=off,sme=off`, set by `smcthreads.sh`): with it a continued fault loses the
  XMM registers. Set it for `run.sh` and `game.sh` too.
- `vnk.c`: VN-like loops in plain C, built for x86 and natively for ARM: the ratio of the two times is the gap to
  native.
- `bench.c`: speed loops (blit, MMX blend, x87, decode, calls, interpreter). Ratios only; memory
  barriers (`STRONGMEM`) cost almost nothing under qemu on x86.
- Truth for a test: run the same `cpu.exe` with the host's x86 Wine.
- Settings: `PREFIX_ENV="BOX64_DYNAREC_X87DOUBLE=1. BOX64_LOG=1."` (the dot: see
  `wowbox64-patches/README.md`).

## Random code against this PC (`fuzz.c`, `fuzz.py`)

`fuzz.exe` generates legal 32-bit instruction sequences from a seed (groups: 1 integer, 2 strings, 4 x87, 8 MMX,
16 SSE integer, 32 SSE float), runs each with three start states and prints a hash of registers, defined flags, memory
and x87/SSE state. `fuzz.py run --presets tso,compat --groups 1 --seeds 1:40000 <dll>...` compares this PC with
WoWBox64 under qemu (`WINE_A64`, `QEMU_A64`), shrinks a differing seed and prints it. Knobs keep what a preset gives
up on purpose out of the comparison (head of `fuzz.c`). `fuzz-expected.txt` holds this PC's values for
`ONLY=fuzz arm-run.sh` (`fuzz.py expect --seeds 1:5000 > fuzz-expected.txt`, again after any change to `fuzz.c`).
`join.c` is the fixed test of patches 0021 and 0022; `fpu.c`, `lock16.c`, `fsmoffs.c`, `joinflags.c` and `faultfpu.c` those of 0023-0029 and 0031 (compare with `fixed.py`; `arm-run.sh` `ONLY=fuzz` checks them against `fixed-expected/`, written by `fixed.py --expect` with all six presets). qemu shows nothing about memory order or LRCPC3.

Groups 1, 2, 8, 16 agree in every preset apart from the open items of `wowbox64-patches/README.md`. Groups 4 (x87)
and 32 (SSE float) still report differences in the strict presets that are not sorted out: the last bit of x87
results (double instead of 80 bits, also when stored as float with a rounding mode), signalling NaN and overflow on
x87 loads, `FIMUL`/`FDIVRP` giving infinity where x86 does not (seed 783, stock too), NaN signs of `DPPS`, the last bit
under a non-default MXCSR.

Open, left on purpose (owner, 2026-12-29: fix the known ones, then stop):

- The float differences above (groups 4 and 32) are not sorted out.
- Threads and accesses across a page boundary: the generator has no groups for them.
- Under qemu the Wine loader once ended with SIGSEGV and no output at all, not even WoWBox64's banner (1 of 572
  sessions of `run 1 1 1 ...` with a fresh wineserver each, preset stab; 302 more with core dumps on: none). Two runs
  of `fuzz.py` ended like this before; their chunks pass when run again. Whether qemu, Wine or WoWBox64 failed is not known.

## Games

```sh
LLVM_MINGW=<llvm-mingw> tools/vnlab/wowbox64/build-wine-a64.sh /some/dir       # once, ~40 min
export WINE_A64=/some/dir/wine
tools/vnlab/wowbox64/game.sh --prefix t --timeout 600 --keys "sleep 60; click 640 500" game.exe
tools/vnlab/wowbox64/game.sh --dll wowbox64-0.4.5-vn.tzst ... game.exe        # another build
tools/vnlab/run.sh --prefix t-x86 --locale ja ... game.exe                     # the same, native x86
```

* The preset is the app default, "Performance (TSO)"; `--preset compat`, `--box VAR=VALUE` to
  narrow a fault down. Default locale is Japanese.
* One prefix is about 800 MB. Set `VNLAB_VAR` to keep prefixes and results out of the shared lab.
* Under qemu everything is many times slower than on a phone: give long timeouts and waits, and
  never judge speed by it. `wine.log` has WoWBox64's banner, so the build in use can be checked.

Notes for runs:
- RealLive games need `TZ=Asia/Tokyo`.
- qemu uses `-cpu max`; `QEMU_CPU=neoverse-n1` hides LRCPC2 (see `../research/n25-boxlab.md`).
- Set `QEMU_CPU=max,sve=off,sme=off` for tests that continue after a fault: with SVE qemu loses the XMM registers
  (`suspend.sh` does).
- `seh-first.c`: small guest exception check.

## Seen and left open

- A second rare hang with exceptions in several threads, seen twice under qemu (not the walk of patch 0030 in one of
  the two): a thread spins at the `HLT` of `smcthreads.c` mode `except` (about 2 in 1000 processes). Cause not found;
  not seen on real ARM. A HANG prints where each thread stands.
- Seen once each under qemu, not looked into: the loader ending with a segmentation fault in a `suspend.exe` run,
  "cannot start, error 731" from `CreateProcess` (walk slowed down), and `seh.priv` CRASH/HANG in `run.sh` on a build
  without 0030.
- If a thread still holds a Box64 lock after all the tries to stop it, `GetThreadContext` answers with the registers of
  its last system call (read in the code, not seen).

`trial/` holds patches that are built for the ARM lab only and never published (the publish workflow takes
`wowbox64-patches/*.patch`):
- `0035-locked-atomics-order-by-themselves.patch`: no extra barriers around locked instructions done by a full-barrier
  atomic (`locklit.c`). Run 28: correct on six machines, per locked add 9.5 -> 5.3 ns, about 0.2 % of a core in a game:
  left out, the gain is too small for a change of memory order.
- `x87-truncate-first.patch`: FISTP tests "round toward zero" first and rounds in one step (`fist.c`, the FEX lab).
