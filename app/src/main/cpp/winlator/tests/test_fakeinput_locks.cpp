// The hooks sit in every Wine process. Where no controller is open they must not take a lock:
// write() and close() are used in signal handlers and between fork() and exec().
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <pthread.h>
#include <sys/time.h>
#include <sys/uio.h>
#include <sys/wait.h>
#include <unistd.h>

static int sink;

static void from_signal(int) { (void)!write(sink, "s", 1); }

static void* writer(void* stop) {
    while (!__atomic_load_n(static_cast<int*>(stop), __ATOMIC_RELAXED)) {
        (void)!write(sink, "t", 1);
        iovec part{const_cast<char*>("v"), 1};
        (void)!writev(sink, &part, 1);
    }
    return nullptr;
}

static int fail(const char* what) {
    fprintf(stderr, "FAIL: %s\n", what);
    return 1;
}

int main(int argc, char** argv) {
    const bool signals = argc > 1 && !strcmp(argv[1], "signal");
    sink = open("/dev/null", O_WRONLY);
    if (signals) {
        // A handler that writes, interrupting a write: hangs if write() holds a lock.
        signal(SIGPROF, from_signal);
        itimerval every{{0, 50}, {0, 50}};
        setitimer(ITIMER_PROF, &every, nullptr);
        for (int i = 0; i < 2000000; ++i) (void)!write(sink, "m", 1);
        puts("signal handler: no hang");
        return 0;
    }
    // A child forked while another thread is inside a hook: hangs if it inherited a held lock.
    int stop = 0;
    pthread_t thread;
    pthread_create(&thread, nullptr, writer, &stop);
    for (int i = 0; i < 3000; ++i) {
        pid_t child = fork();
        if (child == 0) {
            alarm(2);
            (void)!write(sink, "c", 1);
            close(sink);
            _exit(0);
        }
        int status = 0;
        if (waitpid(child, &status, 0) != child || !WIFEXITED(status)) return fail("a forked child hung");
    }
    __atomic_store_n(&stop, 1, __ATOMIC_RELAXED);
    pthread_join(thread, nullptr);
    puts("fork: no hang");
    return 0;
}
