// Replacement for the middle of find_file_in_dir() in the shipped ntdll.so (aarch64 0x525c0-0x52804: the VFAT ioctl code, which
// Android never allows), the bytes of the "Second half of the FUSE entry" in assets/wine_binary_patches. Test: fuse-lookup-ntdll-test.c
//   aarch64-linux-gnu-as fuse-lookup-ntdll.s -o t.o && aarch64-linux-gnu-ld -T fuse-lookup-ntdll.ld t.o -o t.elf
// Locals: x29-8 root_fd, -16 unix_name, -20 pos, -32 name, -36 length; sp+0x288 struct stat, sp+795 is_name_8_dot_3.
.section .hook,"ax"
  b question                    // was: ldur w0, [x29, #-8] before the first fstatat()
back:
.section .text
  // Only names like "ABCD~XYZ" can be one of Wine's short names. All others used to list the folder ("BSA", "Voice").
  strb w0, [sp, #795]
  cbz w0, notshort
  ldur w8, [x29, #-36]
  cmp w8, #8
  b.lt notshort
  ldur x9, [x29, #-32]
  ldrh w8, [x9, #8]
  cmp w8, #'~'
  b.eq list
notshort:
  strb wzr, [sp, #795]
  str xzr, [sp, #0x288]
  bl known
  cbnz w0, not_found
  ldur w0, [x29, #-8]
  ldur x1, [x29, #-16]
  bl get_dir_case_sensitivity
  and w8, w0, #0xff
  cbnz w8, list
  // The folder ignores case. Remember the drive if it is no disk partition (device major 0): there only some folders ignore case.
  ldr x8, [sp, #0x288]
  cbz x8, not_found
  tst x8, #0xfff00
  b.ne not_found
  adrp x9, slot
  str x8, [x9, #:lo12:slot]
  b not_found

  // "name?" is where Wine keeps reparse points; shared storage cannot hold them.
question:
  ldursw x8, [x29, #-36]
  subs x8, x8, #1
  b.lt 1f
  ldur x9, [x29, #-32]
  ldrh w8, [x9, x8, lsl #1]
  cmp w8, #'?'
  b.ne 1f
  bl known
  cbnz w0, not_found
  ldur x8, [x29, #-16]
  ldursw x9, [x29, #-20]
  add x8, x8, x9
  mov w9, #'/'
  sturb w9, [x8, #-1]
1:ldur w0, [x29, #-8]
  b back

  // Is the parent folder on the remembered drive? Leaves unix_name ending before the '/', st_dev in sp+0x288.
known:
  str x30, [sp, #0x48]
  mov w0, wzr
  ldursw x9, [x29, #-20]
  subs x9, x9, #1
  b.le 2f
  ldur x1, [x29, #-16]
  strb wzr, [x1, x9]
  ldur w0, [x29, #-8]
  add x2, sp, #0x288
  mov w3, wzr
  bl fstatat
  cmp w0, #0
  mov w0, wzr
  b.ne 2f
  adrp x9, slot
  ldr x9, [x9, #:lo12:slot]
  ldr x8, [sp, #0x288]
  cmp x8, x9
  cset w0, eq
2:ldr x30, [sp, #0x48]
  ret
