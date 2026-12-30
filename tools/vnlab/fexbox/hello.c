/* hello.exe [hold-ms]: what a program start costs; with an argument it then waits, so that its memory can be read. */
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
int main(int argc, char **argv) {
    puts("hello");
    fflush(stdout);
    if (argc > 1) Sleep(atoi(argv[1]));
    return 0;
}
