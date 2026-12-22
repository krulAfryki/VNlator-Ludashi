# x86 emulation (WoWBox64, FEXCore, Box64) as a cause of VN problems

2026-12-22. Method: app source, bundled binaries (llvm-objdump), upstream box64/FEX git history. No ARM device; nothing here ran under an emulator.

## Summary
(being written)

## Findings

### 1. WoWBox64 0.4.4 loops forever on any guest write to a bad address (and newer releases still do)
- Breaks: any 32-bit VN under WoWBox64 (the default emulator for new containers) that writes to a read-only, no-access, reserved or
  unmapped page: a real game bug (hang at 100% CPU instead of a crash box), `IsBadWritePtr`, commit-on-fault allocators, protectors and
  wrappers that use write-protect traps.
- Evidence **[source]**: box64 `v0.4.4:wine/wow64/wowbox64.c`, `BTCpuResetToConsistentState`: for a write access violation with address
  != 0 it calls `unprotectDB(addr)` and then `NtContinue(ctx)` without checking that the page was one the dynarec had protected. Same
  in the bundled `wowbox64.dll` (RVA 0x25e0, "WowBox64 arm64 v0.4.4 564a07d": `cbz x0` on the address, `bl unprotectDB`, `blr
  NtContinue`). The store is retried, faults again, and so on. Wine calls this hook before its own exception dispatch
  (`dlls/ntdll/signal_arm64.c` KiUserExceptionDispatcher), so `+seh` logs stay silent.
- Also in `v0.4.5-2`. Fixed only on upstream main by 3266f6c4 (2026-12-21, "Added arch state recovery support"): it retries only if
  `getProtection(addr) & PROT_DYNAREC` (or the page is writable again) and otherwise raises a proper guest exception.
- Candidate cause (**[guess]**) for: IMHHW "unhandled exception, then spun at 100%", BGI crack "spins at 100% under WoWBox64".
- Fix: build our own `wowbox64.dll` in CI (llvm-mingw, upstream CMake `wine/wow64`; box64 release.yml does it) from v0.4.4 plus a
  backport of the write-fault check (about 15 lines), or from a pinned main commit >= 3266f6c4. Alternative: byte patch of the DLL.
  Risk: main has 900+ commits since 0.4.4; the small backport is safer. Needs device test.
- Phone check: a tiny 32-bit test (VirtualAlloc PAGE_READONLY, vectored handler, write) must call the handler; prediction: WoWBox64
  0.4.4 hangs, FEXCore passes. Add it as VNprobe `seh.write_fault`.

### 2. WoWBox64 0.4.4 gives wrong CPU exceptions (protected / cracked-wrapper exes, engine SEH)
- **[source]** `v0.4.4:src/os/emit_signal_wine.c`: privileged instructions (`native_priv` -> SIGSEGV) become
  STATUS_ACCESS_VIOLATION with EXCEPTION_NONCONTINUABLE and no parameters (Windows: STATUS_PRIVILEGED_INSTRUCTION, continuable);
  illegal instruction and integer divide by zero are also NONCONTINUABLE (a handler that returns "continue execution" fails).
- **[source]** `v0.4.4:src/dynarec/arm64/dynarec_arm64_00.c` case 0xCC: in 32-bit code INT3 raises nothing unless an x86 SIGTRAP
  handler is registered (never under Wine), so execution just continues. Anti-debug checks that expect the exception go wrong.
- **[source]** 0.4.4 does not copy the live registers into the guest context for faults inside JIT code, so a handler sees the
  registers of the last system call (upstream a489cfe7, in v0.4.5-2, fixes that part; it also fixes a 32-bit truncation of the host PC).
- Main still has no PRIVILEGED_INSTRUCTION for the Android (non Windows-on-ARM) build. FEXCore delivered it correctly in the owner's
  BGI log. So: **for any packed/protected exe use FEXCore.**
