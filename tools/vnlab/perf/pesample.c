/* Samples where the CPU time of Wine processes is spent (perf_event cpu-clock, works without a PMU).
 *   pesample OUT [HZ] -- command...
 * Only processes with VNPERF=1 in their environment are kept; run.sh --env VNPERF=1 sets it.
 * OUT gets "M pid maps-line" records and "S pid comm n ip ip ..." stacks (leaf first). See pesym.py. */
#define _GNU_SOURCE
#include <linux/perf_event.h>
#include <sys/syscall.h>
#include <sys/mman.h>
#include <sys/wait.h>
#include <unistd.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <dirent.h>
#include <time.h>
#include <stdint.h>

#define MAXCPU 64
#define PAGES 256
#define MAXPID 4096

struct proc { int pid, tagged; char comm[32]; long maps_at; } procs[MAXPID];
static int nprocs;
static FILE *out;

static long now_ms(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1000 + t.tv_nsec / 1000000; }

static void dump_maps(struct proc *p)
{
    char path[64], line[1024]; FILE *f;
    snprintf(path, sizeof path, "/proc/%d/maps", p->pid);
    if (!(f = fopen(path, "r"))) return;
    while (fgets(line, sizeof line, f)) if (strchr(line, '/')) fprintf(out, "M %d %s", p->pid, line);
    fclose(f);
    snprintf(path, sizeof path, "/proc/%d/comm", p->pid);
    if ((f = fopen(path, "r"))) { if (fgets(p->comm, sizeof p->comm, f)) p->comm[strcspn(p->comm, "\n ")] = 0; fclose(f); }
}

static struct proc *lookup(int pid)
{
    char path[64], buf[65536]; FILE *f; size_t n, i; struct proc *p; int k;
    for (k = 0; k < nprocs; k++) if (procs[k].pid == pid) return &procs[k];
    if (nprocs == MAXPID) return NULL;
    snprintf(path, sizeof path, "/proc/%d/environ", pid);
    if (!(f = fopen(path, "r"))) return NULL;
    n = fread(buf, 1, sizeof buf - 1, f); fclose(f); buf[n] = 0;
    p = &procs[nprocs++];
    p->pid = pid; p->tagged = 0; p->maps_at = 0;
    for (i = 0; i < n; i += strlen(buf + i) + 1) if (!strcmp(buf + i, "VNPERF=1")) p->tagged = 1;
    return p;
}

int main(int argc, char **argv)
{
    int hz = 2000, cmd = 0, i, cpus = sysconf(_SC_NPROCESSORS_ONLN), status = 0, fd[MAXCPU];
    struct perf_event_mmap_page *ring[MAXCPU];
    struct perf_event_attr a;
    pid_t child;
    size_t psz = sysconf(_SC_PAGESIZE), dsz = PAGES * psz;

    for (i = 2; i < argc; i++) { if (!strcmp(argv[i], "--")) { cmd = i + 1; break; } hz = atoi(argv[i]); }
    if (!cmd || cmd >= argc) { fprintf(stderr, "usage: pesample OUT [HZ] -- command...\n"); return 2; }
    if (!(out = fopen(argv[1], "w"))) { perror(argv[1]); return 1; }
    fprintf(out, "H %d\n", hz);
    memset(&a, 0, sizeof a);
    a.size = sizeof a; a.type = PERF_TYPE_SOFTWARE; a.config = PERF_COUNT_SW_CPU_CLOCK;
    a.sample_period = 1000000000 / hz;
    a.sample_type = PERF_SAMPLE_TID | PERF_SAMPLE_CALLCHAIN;
    a.sample_max_stack = 24;
    a.exclude_callchain_kernel = 1;
    for (i = 0; i < cpus && i < MAXCPU; i++) {
        if ((fd[i] = syscall(SYS_perf_event_open, &a, -1, i, -1, 0)) < 0) { perror("perf_event_open"); return 1; }
        ring[i] = mmap(NULL, dsz + psz, PROT_READ | PROT_WRITE, MAP_SHARED, fd[i], 0);
        if (ring[i] == MAP_FAILED) { perror("mmap"); return 1; }
    }
    if (!(child = fork())) { execvp(argv[cmd], argv + cmd); perror("exec"); _exit(127); }
    for (;;) {
        int done = waitpid(child, &status, WNOHANG) == child;
        for (i = 0; i < cpus && i < MAXCPU; i++) {
            unsigned char *data = (unsigned char *)ring[i] + psz, rec[4096];
            uint64_t head = __atomic_load_n(&ring[i]->data_head, __ATOMIC_ACQUIRE), tail = ring[i]->data_tail;
            while (tail < head) {
                struct perf_event_header *h = (void *)rec;
                size_t k, size;
                for (k = 0; k < sizeof *h; k++) rec[k] = data[(tail + k) % dsz];
                size = h->size;
                if (size <= sizeof rec) {
                    for (k = sizeof *h; k < size; k++) rec[k] = data[(tail + k) % dsz];
                    if (h->type == PERF_RECORD_SAMPLE) {
                        uint32_t pid = *(uint32_t *)(rec + 8);
                        uint64_t n = *(uint64_t *)(rec + 16), *ips = (uint64_t *)(rec + 24);
                        struct proc *p = pid ? lookup(pid) : NULL;
                        if (p && p->tagged) {
                            if (now_ms() - p->maps_at > 1500) { dump_maps(p); p->maps_at = now_ms(); }
                            fprintf(out, "S %u %s", pid, p->comm);
                            for (k = 0; k < n; k++) if (ips[k] < (uint64_t)-4096) fprintf(out, " %llx", (unsigned long long)ips[k]);
                            /* no user entry: the sample was taken in the kernel */
                            fprintf(out, "%s\n", (h->misc & PERF_RECORD_MISC_CPUMODE_MASK) == PERF_RECORD_MISC_KERNEL ? " K" : "");
                        }
                    }
                }
                tail += size;
            }
            __atomic_store_n(&ring[i]->data_tail, tail, __ATOMIC_RELEASE);
        }
        if (done) break;
        usleep(20000);
    }
    fclose(out);
    return WIFEXITED(status) ? WEXITSTATUS(status) : 1;
}
