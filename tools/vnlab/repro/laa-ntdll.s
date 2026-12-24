// Replacement for virtual_set_large_address_space() in the shipped ntdll.so (aarch64 0xaf020, 168 bytes), the bytes of the
// last ntdll.so entry in assets/wine_binary_patches. Test: tools/vnlab/repro/laa-ntdll-test.c
.text
f:
  stp x29, x30, [sp, #-16]!
  mov x29, sp
  bl is_wow64
  cbnz w0, wow
  adrp x9, as_start
  mov x8, #0x10000
  str x8, [x9, #:lo12:as_start]
  ldr w8, main_image_info+0x2c
  and w8, w8, #0x600000
  cmp w8, #0x600, lsl #12
  b.ne done
  mov x0, xzr
  mov x1, #0x7ffe0000
  bl free_reserved_memory
  b done
wow:
  adr x0, name
  bl getenv
  cbz x0, big
  ldrb w0, [x0]
  cmp w0, #'0'
  b.ne big
  ldr w8, main_image_info+0x2c
  tbnz w8, #5, big
  mov w8, #0x7fffffff
  b store
big:
  mov x8, #0xffffffff
store:
  adrp x9, wowlim
  str x8, [x9, #:lo12:wowlim]
done:
  adrp x8, as_start
  ldr x9, [x8, #:lo12:as_limit]
  str x9, [x8, #:lo12:user_limit]
  str x9, [x8, #:lo12:ws_limit]
  ldp x29, x30, [sp], #16
  ret
name:
  .asciz "WINE_LARGE_ADDRESS_AWARE"
