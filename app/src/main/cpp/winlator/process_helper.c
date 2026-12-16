#define _GNU_SOURCE  
#include <jni.h>
#include <sched.h>
#include <errno.h>
#include <string.h>
#include <sys/types.h>
#include <unistd.h>
#include <dirent.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <pthread.h>
#include <sys/mman.h>

JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_ProcessHelper_nativeSetProcessAffinity(
        JNIEnv *env, jclass clazz, jint pid, jint mask) {
    cpu_set_t cpuset;
    CPU_ZERO(&cpuset);

    for (int i = 0; i < 32; i++) {
        if (mask & (1 << i))
            CPU_SET(i, &cpuset);
    }

    int result = sched_setaffinity((pid_t) pid, sizeof(cpuset), &cpuset);

    return result == 0 ? 0 : errno;
}

JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_ProcessHelper_nativeGetProcessAffinity(
        JNIEnv *env, jclass clazz, jint pid) {
    cpu_set_t cpuset;
    CPU_ZERO(&cpuset);

    if (sched_getaffinity((pid_t) pid, sizeof(cpuset), &cpuset) != 0)
        return -1; 

    int mask = 0;
    for (int i = 0; i < 32; i++) {
        if (CPU_ISSET(i, &cpuset))
            mask |= (1 << i);
    }
    return mask;
}

/* Sets the affinity of every thread of a process (new threads inherit it, but Wine creates them
 * from many places, so the enforcer reapplies). Threads that already have the mask are skipped.
 * Returns the number of threads changed, -1 when the process cannot be read. */
JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_ProcessHelper_nativeSetAllThreadsAffinity(
        JNIEnv *env, jclass clazz, jint pid, jint mask) {
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/task", (int) pid);
    DIR *dir = opendir(path);
    if (!dir) return -1;

    cpu_set_t wanted;
    CPU_ZERO(&wanted);
    for (int i = 0; i < 32; i++)
        if (mask & (1 << i)) CPU_SET(i, &wanted);

    int changed = 0;
    struct dirent *entry;
    while ((entry = readdir(dir)) != NULL) {
        if (entry->d_name[0] < '0' || entry->d_name[0] > '9') continue;
        pid_t tid = (pid_t) atoi(entry->d_name);
        cpu_set_t current;
        CPU_ZERO(&current);
        if (sched_getaffinity(tid, sizeof(current), &current) == 0 && CPU_EQUAL(&current, &wanted))
            continue;
        if (sched_setaffinity(tid, sizeof(wanted), &wanted) == 0) changed++;
    }
    closedir(dir);
    return changed;
}

/* RAM ballast for the device simulation: 16 MB chunks of incompressible data that stay resident
 * so the guest sees less free memory (zram cannot squeeze random data). */
#define BALLAST_CHUNK ((size_t) 16 * 1024 * 1024)
#define BALLAST_MAX_CHUNKS 2048
static void *ballast_chunks[BALLAST_MAX_CHUNKS];
static int ballast_count = 0;
static pthread_mutex_t ballast_lock = PTHREAD_MUTEX_INITIALIZER;

static void ballast_fill(void *memory) {
    uint64_t *words = (uint64_t *) memory;
    uint64_t x = 0x9E3779B97F4A7C15ull ^ (uint64_t) (uintptr_t) memory ^ (uint64_t) ballast_count * 0xBF58476D1CE4E5B9ull;
    size_t count = BALLAST_CHUNK / sizeof(uint64_t);
    for (size_t i = 0; i < count; i++) {
        x ^= x << 13; x ^= x >> 7; x ^= x << 17;
        words[i] = x;
    }
}

/* Grows or shrinks the ballast to targetMb (rounded to 16 MB). Returns the size now held, in MB. */
JNIEXPORT jlong JNICALL
Java_com_winlator_cmod_core_ProcessHelper_nativeSetBallast(JNIEnv *env, jclass clazz, jlong targetMb) {
    pthread_mutex_lock(&ballast_lock);
    long target = (long) (targetMb / 16);
    if (target < 0) target = 0;
    if (target > BALLAST_MAX_CHUNKS) target = BALLAST_MAX_CHUNKS;
    while (ballast_count > target) {
        munmap(ballast_chunks[--ballast_count], BALLAST_CHUNK);
        ballast_chunks[ballast_count] = NULL;
    }
    while (ballast_count < target) {
        void *memory = mmap(NULL, BALLAST_CHUNK, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (memory == MAP_FAILED) break;
        ballast_fill(memory);
        ballast_chunks[ballast_count++] = memory;
    }
    jlong held = (jlong) ballast_count * 16;
    pthread_mutex_unlock(&ballast_lock);
    return held;
}
