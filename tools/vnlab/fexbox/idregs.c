/* Prints the CPU ID registers as Wine's wineboot writes them to
 * HKLM\HARDWARE\DESCRIPTION\System\CentralProcessor\0 ("CP xxxx"), where WoWBox64 and FEX read the CPU features.
 * SVE is hidden (PFR0.SVE and ZFR0 zero): phones do not offer it to programs, the runners' Neoverse CPUs do. */
#include <stdio.h>
#define R(name, reg, keep) do { unsigned long v; __asm__("mrs %0, " reg : "=r"(v)); v &= (keep); \
    printf("\"CP " name "\"=hex(b):"); \
    for (int i = 0; i < 8; i++) printf("%02lx%s", v >> (8 * i) & 255, i < 7 ? "," : "\n"); } while (0)
int main(void) {
    R("4000", "MIDR_EL1", ~0UL);
    R("4020", "ID_AA64PFR0_EL1", ~(0xfUL << 32));
    R("4021", "ID_AA64PFR1_EL1", ~0UL);
    R("4024", "S3_0_C0_C4_4", 0UL);             /* ID_AA64ZFR0_EL1 */
    R("4030", "ID_AA64ISAR0_EL1", ~0UL);
    R("4031", "ID_AA64ISAR1_EL1", ~0UL);
    R("4032", "S3_0_C0_C6_2", ~0UL);            /* ID_AA64ISAR2_EL1 */
    R("4038", "ID_AA64MMFR0_EL1", ~0UL);
    R("4039", "ID_AA64MMFR1_EL1", ~0UL);
    R("403A", "S3_0_C0_C7_2", ~0UL);            /* ID_AA64MMFR2_EL1 */
    R("5801", "CTR_EL0", ~0UL);
    return 0;
}
