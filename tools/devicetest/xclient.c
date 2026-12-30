/* A tiny X11 client that stands in for a game, to test the app's own X server and game screen where
 * Wine cannot run (the emulator). It speaks the wire protocol itself: no libraries, linked static.
 *
 *   vnxtest.exe <socket path | fd:N> <heartbeat file>
 *
 * Draws ONE still picture (blue with a red box in the middle) and draws it again only when the server
 * asks (Expose) or a click changes it, like a visual novel waiting for the player: a picture that is
 * lost and not restored by the app stays lost. Writes "start", "window ok", "tick N", "click x y"
 * (the box turns green), "key N" and "expose" lines to the heartbeat file. */
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/select.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#define BG 0x204080u
#define BOX 0xc83c28u
#define BOX_CLICKED 0x28c850u

static int fd;
static const char *beat;

static void say(const char *format, ...) {
    FILE *f = fopen(beat, "a");
    va_list args;
    if (!f) return;
    va_start(args, format);
    vfprintf(f, format, args);
    va_end(args);
    fputc('\n', f);
    fclose(f);
}

static void put(const void *data, size_t size) {
    const char *p = data;
    while (size) {
        ssize_t n = write(fd, p, size);
        if (n <= 0) { say("write failed"); exit(1); }
        p += n;
        size -= (size_t)n;
    }
}

static void get(void *data, size_t size) {
    char *p = data;
    while (size) {
        ssize_t n = read(fd, p, size);
        if (n <= 0) { say("server closed the connection"); exit(1); }
        p += n;
        size -= (size_t)n;
    }
}

static uint16_t u16(const uint8_t *p) { return (uint16_t)(p[0] | p[1] << 8); }
static uint32_t u32(const uint8_t *p) { return u16(p) | (uint32_t)u16(p + 2) << 16; }

static void request(uint8_t opcode, uint8_t data, const void *body, size_t size, const void *tail, size_t tail_size) {
    uint8_t head[4];
    static const char zero[4];
    size_t pad = (4 - (size + tail_size) % 4) % 4;
    uint16_t words = (uint16_t)((4 + size + tail_size + pad) / 4);
    head[0] = opcode;
    head[1] = data;
    head[2] = (uint8_t)words;
    head[3] = (uint8_t)(words >> 8);
    put(head, 4);
    put(body, size);
    if (tail_size) put(tail, tail_size);
    put(zero, pad);
}

static uint32_t window, gc;
static int width, height, clicked;

/* The whole picture as PutImage strips, as Wine's GDI sends one. */
static void draw(void) {
    int rows = 200000 / (width * 4), y, x;
    uint32_t *strip = malloc((size_t)width * 4 * (size_t)rows);
    if (!strip) exit(1);
    for (y = 0; y < height; y += rows) {
        int h = height - y < rows ? height - y : rows, row;
        struct { uint32_t drawable, gc; uint16_t w, h; int16_t x, y; uint8_t left, depth; uint16_t pad; } image =
            { window, gc, (uint16_t)width, (uint16_t)h, 0, (int16_t)y, 0, 24, 0 };
        for (row = 0; row < h; row++)
            for (x = 0; x < width; x++) {
                int box = x > width / 3 && x < 2 * width / 3 && y + row > height / 3 && y + row < 2 * height / 3;
                strip[row * width + x] = 0xff000000u | (box ? (clicked ? BOX_CLICKED : BOX) : BG);
            }
        request(72, 2 /* ZPixmap */, &image, sizeof(image), strip, (size_t)width * 4 * (size_t)h);
    }
    free(strip);
}

int main(int argc, char **argv) {
    uint8_t setup[12] = { 'l', 0, 11, 0, 0, 0, 0, 0, 0, 0, 0, 0 }, head[8], *info, *screen, event[32];
    uint32_t base, root, ticks = 0;
    size_t length;
    time_t last = 0;

    if (argc < 3) return 2;
    beat = argv[2];
    say("start");
    if (!strncmp(argv[1], "fd:", 3)) fd = atoi(argv[1] + 3);
    else {
        struct sockaddr_un address;
        int i;
        memset(&address, 0, sizeof(address));
        address.sun_family = AF_UNIX;
        strncpy(address.sun_path, argv[1], sizeof(address.sun_path) - 1);
        /* The server starts beside us: wait for it. */
        for (i = 0;; i++) {
            fd = socket(AF_UNIX, SOCK_STREAM, 0);
            if (connect(fd, (struct sockaddr *)&address, sizeof(address)) == 0) break;
            close(fd);
            if (i > 300) { say("no X server at %s", argv[1]); return 1; }
            usleep(100000);
        }
    }
    put(setup, sizeof(setup));
    get(head, 8);
    length = u16(head + 6) * 4u;
    info = malloc(length);
    if (!info) return 1;
    get(info, length);
    if (head[0] != 1) { say("the X server refused the connection"); return 1; }
    base = u32(info + 4);
    screen = info + 32 + ((u16(info + 16) + 3) & ~3) + 8 * info[21];
    root = u32(screen);
    width = u16(screen + 20);
    height = u16(screen + 22);
    window = base | 1;
    gc = base | 2;
    {
        struct { uint32_t id, parent; int16_t x, y; uint16_t w, h, border, class; uint32_t visual, mask, back, events; } create =
            { window, root, 0, 0, (uint16_t)width, (uint16_t)height, 0, 1, 0, 0x2 | 0x800, BG,
              /* KeyPress, ButtonPress, Exposure, StructureNotify */ 1 | 4 | 0x8000 | 0x20000 };
        struct { uint32_t window, property, type; uint8_t format, pad[3]; uint32_t units; } property =
            { window, 67 /* WM_CLASS */, 31 /* STRING */, 8, { 0, 0, 0 }, 24 };
        /* WM_HINTS with the window as its own group, as Wine sets it: the app takes "Starting up" away
         * only for such a window. 64 = WindowGroupHint. */
        uint32_t hints[9] = { 64, 0, 0, 0, 0, 0, 0, 0, window };
        struct { uint32_t window, property, type; uint8_t format, pad[3]; uint32_t units; } hinted =
            { window, 35 /* WM_HINTS */, 35, 32, { 0, 0, 0 }, 9 };
        struct { uint32_t id, drawable, mask; } context = { gc, window, 0 };
        request(1, 0, &create, sizeof(create), NULL, 0);
        request(18, 0, &property, sizeof(property), "vnxtest.exe\0vnxtest.exe", 24);
        request(18, 0, &hinted, sizeof(hinted), hints, sizeof(hints));
        request(55, 0, &context, sizeof(context), NULL, 0);
        request(8, 0, &window, 4, NULL, 0);
    }
    draw();
    say("window ok %dx%d", width, height);
    for (;;) {
        fd_set set;
        struct timeval wait = { 0, 200000 };
        time_t now = time(NULL);
        if (now != last) {
            last = now;
            say("tick %u", ++ticks);
        }
        FD_ZERO(&set);
        FD_SET(fd, &set);
        if (select(fd + 1, &set, NULL, NULL, &wait) <= 0) continue;
        get(event, 32);
        switch (event[0] & 0x7f) {
        case 0: say("X error %d, request %d", event[1], event[10]); break;
        case 1: { /* a reply: read the rest of it */
            uint32_t more = u32(event + 4) * 4;
            while (more) { uint8_t skip[32]; size_t n = more < 32 ? more : 32; get(skip, n); more -= (uint32_t)n; }
            break;
        }
        case 2: say("key %d", event[1]); break;
        case 4:
            say("click %d %d", u16(event + 24), u16(event + 26));
            clicked = 1;
            draw();
            break;
        case 12:
            if (u16(event + 16) == 0) { say("expose"); draw(); }
            break;
        }
    }
}
