fstatat = 0xbe660;
get_dir_case_sensitivity = 0x502c0;
list = 0x52804;
not_found = 0x529c4;
slot = 0xff8e0;
SECTIONS
{
  .hook 0x52548 : { *(.hook) }
  .text 0x525c0 : { *(.text) }
}
