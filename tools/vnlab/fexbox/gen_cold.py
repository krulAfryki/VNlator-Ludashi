#!/usr/bin/env python3
"""Writes cold.c: thousands of different small functions, each run once, then all again. The first pass is mostly
translation (what a visual novel does while it starts and opens new screens), the second only runs translated code.
cold.exe [hold-ms] prints "cold first=<ms> second=<ms> x86-kb=<size of the functions>" and then waits hold-ms."""
import random

N = 4000
r = random.Random(7)
ops = [
    lambda: 'a += b * %du;' % r.randrange(3, 9999),
    lambda: 'b ^= a >> %d;' % r.randrange(1, 31),
    lambda: 'a = (a << %d) | (a >> %d);' % ((k := r.randrange(1, 31)), 32 - k),
    lambda: 'if (a & %du) b += %du; else a -= %du;' % (1 << r.randrange(31), r.randrange(1, 999), r.randrange(1, 999)),
    lambda: 'p[%d] = a + p[%d];' % (r.randrange(64), r.randrange(64)),
    lambda: 'b += p[(a >> %d) & 63];' % r.randrange(20),
    lambda: 'a += (unsigned)((unsigned long long)a * b >> 32);',
    lambda: 'd = d * %d.%d + (double)(b & 1023);' % (r.randrange(1, 3), r.randrange(100)),
    lambda: 'b += ((unsigned char *)p)[%d] == %d;' % (r.randrange(256), r.randrange(256)),
    lambda: 'a %%= %du;' % r.randrange(1000, 100000),
]
out = ['#include <windows.h>', '#include <stdio.h>', '#include <stdlib.h>', 'static unsigned p[64];']
for i in range(N):
    body = ' '.join(r.choice(ops)() for _ in range(r.randrange(8, 24)))
    out.append('__attribute__((noinline)) static unsigned f%d(unsigned a, unsigned b) { double d = a & 255; %s return a + b + (unsigned)(int)d; }' % (i, body))
out.append('typedef unsigned (*fn)(unsigned, unsigned);')
out.append('static const fn all[%d] = {%s};' % (N, ','.join('f%d' % i for i in range(N))))
out.append('''static unsigned pass(double *ms) {
    LARGE_INTEGER a, b, f; unsigned x = 1;
    QueryPerformanceFrequency(&f); QueryPerformanceCounter(&a);
    for (int i = 0; i < %d; i++) x += all[i](x, x >> 3 ^ (unsigned)i);
    QueryPerformanceCounter(&b); *ms = (b.QuadPart - a.QuadPart) * 1000.0 / f.QuadPart;
    return x;
}
int main(int argc, char **argv) {
    double first, second;
    unsigned x = pass(&first) ;
    unsigned y = pass(&second);
    printf("cold first=%%.2f second=%%.2f x86-kb=%%u check=%%u\\n", first, second,
           (unsigned)(((char *)pass - (char *)f0) / 1024), x ^ y);
    fflush(stdout);
    if (argc > 1) Sleep(atoi(argv[1]));
    return 0;
}''' % N)
print('\n'.join(out))
