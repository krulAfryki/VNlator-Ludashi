# WoWBox64 lab (no ARM hardware)

- `run.sh`: VNprobe `seh.*`/`cpu.*` on any number of `wowbox64.dll` builds, one process per test,
  under qemu-aarch64 with a partial ARM64 + i386 Wine 11.9 build (ntdll, wow64, kernel32,
  kernelbase, msvcrt and the server are enough). `wineboot` errors on start are harmless.
- `qemu-write-fault.patch`: **needed in that Wine** (`dlls/ntdll/unix/signal_arm64.c`). qemu-user
  gives no fault status, so Wine sees every write fault as a read and self-modifying code tests
  fail on every build.
- `bench.c`: speed loops (blit, MMX blend, x87, decode, calls, interpreter). Ratios only; memory
  barriers (`STRONGMEM`) cost almost nothing under qemu on x86.
- Truth for a test: run the same `cpu.exe` with the host's x86 Wine.
- Settings: `PREFIX_ENV="BOX64_DYNAREC_X87DOUBLE=1. BOX64_LOG=1."` (the dot: see
  `wowbox64-patches/README.md`).
