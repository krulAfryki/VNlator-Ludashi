#include "w2.h"
/* Locale strings games print in save lists and check at start (Japanese, then the user's own). */
static void hx(const char *s) { for (const BYTE *p = (const BYTE *)s; *p; p++) if (*p >= 32 && *p < 127) putchar(*p); else printf("<%02x>", *p); }

int main(void)
{
    static const LCTYPE t[] = { LOCALE_ILANGUAGE, LOCALE_SLANGUAGE, LOCALE_SENGLANGUAGE, LOCALE_SABBREVLANGNAME, LOCALE_SNATIVELANGNAME, LOCALE_ICOUNTRY, LOCALE_SENGCOUNTRY, LOCALE_IDEFAULTANSICODEPAGE, LOCALE_IDEFAULTCODEPAGE, LOCALE_SLIST, LOCALE_IMEASURE, LOCALE_SDECIMAL, LOCALE_STHOUSAND, LOCALE_SGROUPING, LOCALE_SCURRENCY, LOCALE_SINTLSYMBOL, LOCALE_ICURRDIGITS, LOCALE_SDATE, LOCALE_STIME, LOCALE_SSHORTDATE, LOCALE_SLONGDATE, LOCALE_STIMEFORMAT, LOCALE_SSHORTTIME, LOCALE_IDATE, LOCALE_ITIME, LOCALE_ITLZERO, LOCALE_IDAYLZERO, LOCALE_IMONLZERO, LOCALE_ICENTURY, LOCALE_S1159, LOCALE_S2359, LOCALE_SDAYNAME1, LOCALE_SABBREVDAYNAME7, LOCALE_SMONTHNAME1, LOCALE_SABBREVMONTHNAME12, LOCALE_ICALENDARTYPE, LOCALE_IFIRSTDAYOFWEEK, LOCALE_SISO639LANGNAME, LOCALE_SISO3166CTRYNAME, LOCALE_SYEARMONTH, LOCALE_SNAME };
    SYSTEMTIME st = {2004, 2, 0, 9, 13, 4, 5, 0}; char b[128]; int i, l, r;
    P("userlang=%04x syslang=%04x userlcid=%04lx syslcid=%04lx threadlocale=%04lx ui=%04x sysui=%04x acp=%u", GetUserDefaultLangID(), GetSystemDefaultLangID(), GetUserDefaultLCID(), GetSystemDefaultLCID(), GetThreadLocale(), GetUserDefaultUILanguage(), GetSystemDefaultUILanguage(), GetACP());
    for (l = 0; l < 2; l++)
    {
        LCID lc = l ? 0x409 : 0x411;
        for (i = 0; i < (int)(sizeof(t) / sizeof(t[0])); i++) { b[0] = 0; r = GetLocaleInfoA(lc, t[i] | LOCALE_NOUSEROVERRIDE, b, sizeof(b)); printf("%04lx %04lx r=%d ", lc, t[i], r); hx(b); printf("\n"); }
        for (i = 0; i < 4; i++) { static const DWORD f[] = { DATE_SHORTDATE, DATE_LONGDATE, DATE_YEARMONTH, 0 }; b[0] = 0; r = GetDateFormatA(lc, f[i] | LOCALE_NOUSEROVERRIDE, &st, NULL, b, sizeof(b)); printf("date %lx r=%d ", f[i], r); hx(b); printf("\n"); }
        for (i = 0; i < 4; i++) { static const DWORD f[] = { 0, TIME_NOSECONDS, TIME_FORCE24HOURFORMAT, TIME_NOTIMEMARKER }; b[0] = 0; r = GetTimeFormatA(lc, f[i] | LOCALE_NOUSEROVERRIDE, &st, NULL, b, sizeof(b)); printf("time %lx r=%d ", f[i], r); hx(b); printf("\n"); }
        b[0] = 0; GetDateFormatA(lc, 0, &st, "yyyy/MM/dd (ddd) dddd MMMM gg 'x'", b, sizeof(b)); printf("fmt "); hx(b); printf("\n");
        b[0] = 0; GetTimeFormatA(lc, 0, &st, "HH:mm:ss tt h t", b, sizeof(b)); printf("tfmt "); hx(b); printf("\n");
        b[0] = 0; r = GetNumberFormatA(lc, LOCALE_NOUSEROVERRIDE, "1234567.891", NULL, b, sizeof(b)); printf("num r=%d ", r); hx(b); printf("\n");
        b[0] = 0; r = GetCurrencyFormatA(lc, LOCALE_NOUSEROVERRIDE, "-1234.5", NULL, b, sizeof(b)); printf("cur r=%d ", r); hx(b); printf("\n");
    }
    st.wMonth = 13; SetLastError(0); r = GetDateFormatA(0x411, 0, &st, NULL, b, sizeof(b)); P("bad date r=%d err=%lu", r, GetLastError());
    P("valid lcid 411=%d 1041 codepage 932=%d 936=%d 950=%d 437=%d 1200=%d", IsValidLocale(0x411, LCID_INSTALLED), IsValidCodePage(932), IsValidCodePage(936), IsValidCodePage(950), IsValidCodePage(437), IsValidCodePage(1200));
    P("set thread locale=%d now=%04lx", SetThreadLocale(0x411), GetThreadLocale());
    return 0;
}
