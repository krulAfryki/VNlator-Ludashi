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
