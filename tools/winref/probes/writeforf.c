/* Writes the input files of forf.bat. */
#include <stdio.h>
int main(void)
{
    FILE *f = fopen("sj.txt", "wb");
    fputs("hello \x90\xa2\x8a" "E\r\n", f);
    fclose(f);
    f = fopen("u8.txt", "wb");
    fputs("hello \xe4\xb8\x96\xe7\x95\x8c\r\n", f);
    fclose(f);
    return 0;
}
