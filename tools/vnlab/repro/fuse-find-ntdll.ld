stat = 0xbe450;
__errno = 0xbe3b0;
list = 0x4eb14;
found = 0x4ebac;
nothing = 0x4ebdc;
SECTIONS
{
  .hook1 0x4eb10 : { *(.hook1) }
  .hook2 0x4eb48 : { *(.hook2) }
  .text 0x4eb4c : { *(.text) }
}
