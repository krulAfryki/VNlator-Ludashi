/* LD_PRELOAD for lab Wine on the app's X server: SysV shared memory as memfds whose descriptors
 * go to the server ($XPP_SHM), like the phone's android-sysvshm service. A real SysV id cannot
 * be turned into the descriptor the server asks for. */
#define _GNU_SOURCE
#include <errno.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/shm.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

static struct { int id, fd; size_t size; void *addr; } segs[256];
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

static int announce(uint32_t id, int fd)
{
    struct sockaddr_un a = { .sun_family = AF_UNIX };
    const char *path = getenv("XPP_SHM");
    char ctrl[CMSG_SPACE(sizeof(int))] = {0}, ack = 0;
    struct iovec iov = { &id, sizeof(id) };
    struct msghdr msg = { .msg_iov = &iov, .msg_iovlen = 1, .msg_control = ctrl, .msg_controllen = sizeof(ctrl) };
    struct cmsghdr *c = CMSG_FIRSTHDR(&msg);
    int s = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);

    if (s < 0 || !path) return 0;
    strncpy(a.sun_path, path, sizeof(a.sun_path) - 1);
    c->cmsg_level = SOL_SOCKET; c->cmsg_type = SCM_RIGHTS; c->cmsg_len = CMSG_LEN(sizeof(int));
    memcpy(CMSG_DATA(c), &fd, sizeof(fd));
    if (connect(s, (struct sockaddr *)&a, sizeof(a)) == 0 && sendmsg(s, &msg, 0) == sizeof(id))
        (void)!read(s, &ack, 1);
    close(s);
    return ack;
}

static int find(int id)
{
    for (int i = 0; i < 256; ++i) if (segs[i].id == id && id) return i;
    return -1;
}

int shmget(key_t key, size_t size, int flags)
{
    static unsigned int next;
    int i, fd, id;

    (void)flags;
    if (key != IPC_PRIVATE) { errno = ENOENT; return -1; }
    pthread_mutex_lock(&lock);
    for (i = 0; i < 256 && segs[i].id; ++i) ;
    fd = i < 256 ? memfd_create("xpp-shm", MFD_CLOEXEC) : -1;
    id = (int)((((unsigned)getpid() & 0x3fffff) << 9 | (++next & 0x1ff)) & 0x7fffffff);
    if (fd < 0 || ftruncate(fd, size) || !announce(id, fd))
    {
        if (fd >= 0) close(fd);
        pthread_mutex_unlock(&lock);
        errno = ENOSPC;
        return -1;
    }
    segs[i].id = id; segs[i].fd = fd; segs[i].size = size; segs[i].addr = NULL;
    pthread_mutex_unlock(&lock);
    return id;
}

void *shmat(int id, const void *addr, int flags)
{
    void *p = (void *)-1;
    int i;

    (void)addr; (void)flags;
    pthread_mutex_lock(&lock);
    if ((i = find(id)) >= 0)
    {
        p = mmap(NULL, segs[i].size, PROT_READ | PROT_WRITE, MAP_SHARED, segs[i].fd, 0);
        if (p != MAP_FAILED) segs[i].addr = p;
    }
    else errno = EINVAL;
    pthread_mutex_unlock(&lock);
    return p;
}

int shmdt(const void *addr)
{
    int i, ret = -1;

    pthread_mutex_lock(&lock);
    for (i = 0; i < 256; ++i)
        if (segs[i].id && segs[i].addr == addr)
        {
            ret = munmap(segs[i].addr, segs[i].size);
            segs[i].addr = NULL;
            if (segs[i].fd < 0) segs[i].id = 0;
            break;
        }
    pthread_mutex_unlock(&lock);
    return ret;
}

int shmctl(int id, int cmd, struct shmid_ds *buf)
{
    int i;

    (void)buf;
    pthread_mutex_lock(&lock);
    if (cmd == IPC_RMID && (i = find(id)) >= 0)
    {
        close(segs[i].fd);
        segs[i].fd = -1;
        if (!segs[i].addr) segs[i].id = 0;
    }
    pthread_mutex_unlock(&lock);
    return 0;
}
