// Replacement for the TRACE in read_directory_data_stat() of the shipped ntdll.so (aarch64 0x4eb4c-0x4ebac), the bytes of the
// last ntdll.so entry in assets/wine_binary_patches. Test: fuse-lookup-ntdll-test.c
//   aarch64-linux-gnu-as fuse-find-ntdll.s -o t.o && aarch64-linux-gnu-ld -T fuse-find-ntdll.ld t.o -o t.elf
// Searching an exact name in a folder that ignores case always listed the whole folder, to learn how the name is really
// written. A name that does not exist needs no list, unless it can be one of Wine's short names ("ABCD~XYZ.DAT").
.section .hook1,"ax"            // 0x4eb10, the folder ignores case; was: b list
  b ignores_case
.section .hook2,"ax"            // 0x4eb48, after stat(); was: b to the TRACE
  b found
.section .text
ignores_case:
  ldr x8, [sp, #16]
  ldr x8, [x8]                  // unix_name
1:ldrb w9, [x8], #1
  cmp w9, #'~'
  b.eq list
  cbnz w9, 1b
  ldr x8, [sp, #16]
  ldr x0, [x8]
  add x1, sp, #0x28
  bl stat
  cbz w0, list
  bl __errno
  ldr w8, [x0]
  cmp w8, #2                    // ENOENT
  b.ne list
  b nothing                     // success without an entry: STATUS_NO_SUCH_FILE
