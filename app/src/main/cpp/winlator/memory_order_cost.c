// What x86 memory order costs on this phone. WoWBox64 0.4.5-vn gets it with the CPU's ordered loads and stores
// (LDAPUR, STLUR): on some ARM CPUs they are as fast as plain ones, on others a copy loop takes many times longer, and
// nothing but a measurement tells which. There ordered stores with plain loads can still be free. Also built by the ARM lab: gcc -O2 -DORDER_COST_MAIN memory_order_cost.c
#define _GNU_SOURCE
#include <sched.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <sys/auxv.h>
#include <time.h>

#define COUNT 2048
#define DISTANCE 40  // LZ: how far back the copied byte was written

// w9 = element, x0 = source, x1 = target, x2 = count
#define LOOP(load, store, step)                                                                                     \
    do {                                                                                                            \
        register const uint8_t *s __asm__("x0") = src;                                                              \
        register uint8_t *d __asm__("x1") = dst;                                                                    \
        register long n __asm__("x2") = COUNT;                                                                      \
        __asm__ volatile("1: " load "\n\t add x0, x0, #" step "\n\t " store "\n\t add x1, x1, #" step               \
                         "\n\t subs x2, x2, #1\n\t b.ne 1b" : "+r"(s), "+r"(d), "+r"(n) :: "x9", "memory", "cc");   \
    } while (0)
#define LDAPURB ".inst 0x19400009"   // ldapurb w9, [x0]
#define STLURB ".inst 0x19000029"    // stlurb  w9, [x1]
#define LDAPUR ".inst 0x99400009"    // ldapur  w9, [x0]
#define STLUR ".inst 0x99000029"     // stlur   w9, [x1]

static void plainWords(const uint8_t *src, uint8_t *dst) { LOOP("ldr w9, [x0]", "str w9, [x1]", "4"); }
static void orderedWords(const uint8_t *src, uint8_t *dst) { LOOP(LDAPUR, STLUR, "4"); }
static void plainBytes(const uint8_t *src, uint8_t *dst) { LOOP("ldrb w9, [x0]", "strb w9, [x1]", "1"); }
static void orderedBytes(const uint8_t *src, uint8_t *dst) { LOOP(LDAPURB, STLURB, "1"); }

static void storeWords(const uint8_t *src, uint8_t *dst) { LOOP("ldr w9, [x0]", STLUR, "4"); }
static void storeBytes(const uint8_t *src, uint8_t *dst) { LOOP("ldrb w9, [x0]", STLURB, "1"); }

static double now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1e9 + t.tv_nsec;
}

typedef struct { int cpu; double plain, stores, full; } Cost;

typedef void (*Copy)(const uint8_t *, uint8_t *);

// ns per element: plain, ordered stores, ordered loads and stores. The clock of an idle core rises while this runs, so
// they take turns and the fastest pass of each counts.
static void compare(const Copy copy[3], const uint8_t *src, uint8_t *dst, double out[3]) {
    out[0] = out[1] = out[2] = 1e30;
    for (int i = 0; i < 120; i++) {
        double t = now();
        copy[i % 3](src, dst);
        t = (now() - t) / COUNT;
        if (t < out[i % 3]) out[i % 3] = t;
    }
}

static void *measure(void *arg) {
    Cost *c = arg;
    uint8_t src[COUNT * 4 + 64], dst[COUNT * 4 + 64];
    cpu_set_t set;
    CPU_ZERO(&set);
    CPU_SET(c->cpu, &set);
    if (sched_setaffinity(0, sizeof set, &set)) return NULL;
    memset(src, 1, sizeof src);
    memset(dst, 2, sizeof dst);
    const Copy words[3] = {plainWords, storeWords, orderedWords}, bytes[3] = {plainBytes, storeBytes, orderedBytes};
    double w[3], b[3];
    compare(words, src, dst, w);
    compare(bytes, dst, dst + DISTANCE, b);
    // the worse of the two loops, as if the plain copy had taken the time of the word loop
    c->plain = w[0];
    for (int i = 1; i < 3; i++) {
        double worst = w[i] / w[0] > b[i] / b[0] ? w[i] / w[0] : b[i] / b[0];
        *(i == 1 ? &c->stores : &c->full) = worst * w[0];
    }
    return NULL;
}

// Per CPU of the mask: ns per element plain, with ordered stores, with ordered loads and stores; 0 where it could not be measured.
// Returns 0 when the CPU has no such instructions.
int memoryOrderCost(unsigned mask, float out[96]) {
#ifdef __aarch64__
    memset(out, 0, 96 * sizeof *out);
    unsigned long need = 1ul << 25 | 1ul << 26;  // HWCAP_USCAT | HWCAP_ILRCPC
    if ((getauxval(AT_HWCAP) & need) != need) return 0;
    for (int cpu = 0; cpu < 32; cpu++) {
        if (!(mask >> cpu & 1)) continue;
        Cost c = {cpu, 0, 0, 0};
        pthread_t thread;  // its own thread: the caller keeps its affinity
        if (pthread_create(&thread, NULL, measure, &c)) continue;
        pthread_join(thread, NULL);
        out[cpu * 3] = (float) c.plain;
        out[cpu * 3 + 1] = (float) c.stores;
        out[cpu * 3 + 2] = (float) c.full;
    }
    return 1;
#else
    return 0;
#endif
}

#ifdef ORDER_COST_MAIN
#include <stdio.h>
int main(void) {
    float t[96];
    double start = now();
    if (!memoryOrderCost(15, t)) return puts("no LRCPC2"), 0;
    start = now() - start;
    for (int i = 0; i < 4; i++)
        printf("order cost cpu%d plain %.2f stores %.2f full %.2f ns\n", i, t[i * 3], t[i * 3 + 1], t[i * 3 + 2]);
    printf("measured in %.1f ms\n", start / 1e6);
    return 0;
}
#else
#include <jni.h>
JNIEXPORT jfloatArray JNICALL
Java_com_winlator_cmod_box64_MemoryOrder_nativeCost(JNIEnv *env, jclass clazz, jint mask) {
    float t[96];
    if (!memoryOrderCost((unsigned) mask, t)) return NULL;
    jfloatArray result = (*env)->NewFloatArray(env, 96);
    if (result) (*env)->SetFloatArrayRegion(env, result, 0, 96, t);
    return result;
}
#endif
