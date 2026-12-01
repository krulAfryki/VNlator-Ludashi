/*
 * Fake libmediandk for host tests of the vnnamc GStreamer plugin.
 *
 * Emulates a hardware MediaCodec decoder: limited input slots, decoder latency,
 * INFO_OUTPUT_FORMAT_CHANGED before the first frame, EOS, flush, and the output
 * layouts real devices use (FAKE_AMC_LAYOUT):
 *   nv12      color-format 21, stride aligned to 128, slice-height aligned to 32
 *   qcom32m   Qualcomm VENUS NV12 (0x7FA30C04): chroma plane 4 KiB aligned
 *   i420      color-format 19 (planar)
 *   imagedata flexible format with a MediaImage2 "image-data" description (planar,
 *             chroma planes in V,U order to prove the description is honoured)
 *   p010      10-bit semi-planar, 16-bit samples, MSB aligned
 * The coded height is aligned to 16 and the picture is described by crop-*.
 * Pixel values encode the timestamp: Y = (pts*7+x)&0xff inside the picture,
 * U = (pts*3)&0xff, V = (pts*5)&0xff; padding is 0xEE so crop mistakes show.
 * "video/hevc" reports a Google software codec, which the plugin must not register.
 */
#define _GNU_SOURCE
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>

typedef int32_t media_status_t;
typedef struct {
    int32_t offset, size;
    int64_t presentationTimeUs;
    uint32_t flags;
} AMediaCodecBufferInfo;

#define MAX_ENTRIES 32
typedef struct AMediaFormat {
    struct { char key[32]; int kind; int32_t i; char s[64]; void *buf; size_t size; } e[MAX_ENTRIES];
    int count;
} AMediaFormat;

#define SLOTS 4
#define LATENCY 2
typedef struct AMediaCodec {
    char name[64];
    int width, height;
    int max_input;
    bool format_reported, eos_in, eos_out;
    int64_t pending[64]; int npending;      /* queued input timestamps awaiting output */
    uint8_t *in[SLOTS]; bool in_busy[SLOTS];
    uint8_t *out; size_t out_size; bool out_busy;
} AMediaCodec;

static const char *layout(void) { const char *l = getenv("FAKE_AMC_LAYOUT"); return l ? l : "nv12"; }
static int align(int v, int a) { return (v + a - 1) / a * a; }

/* ---- AMediaFormat ---- */
AMediaFormat *AMediaFormat_new(void) { return calloc(1, sizeof(AMediaFormat)); }
media_status_t AMediaFormat_delete(AMediaFormat *f)
{
    for (int i = 0; i < f->count; i++) free(f->e[i].buf);
    free(f);
    return 0;
}
static int find(AMediaFormat *f, const char *key, bool create)
{
    for (int i = 0; i < f->count; i++) if (!strcmp(f->e[i].key, key)) return i;
    if (!create || f->count == MAX_ENTRIES) return -1;
    snprintf(f->e[f->count].key, sizeof(f->e[0].key), "%s", key);
    return f->count++;
}
void AMediaFormat_setInt32(AMediaFormat *f, const char *k, int32_t v) { int i = find(f, k, true); f->e[i].kind = 1; f->e[i].i = v; }
void AMediaFormat_setString(AMediaFormat *f, const char *k, const char *v) { int i = find(f, k, true); f->e[i].kind = 2; snprintf(f->e[i].s, sizeof(f->e[i].s), "%s", v); }
void AMediaFormat_setBuffer(AMediaFormat *f, const char *k, const void *d, size_t n)
{
    int i = find(f, k, true);
    f->e[i].kind = 3; free(f->e[i].buf); f->e[i].buf = malloc(n); memcpy(f->e[i].buf, d, n); f->e[i].size = n;
}
bool AMediaFormat_getInt32(AMediaFormat *f, const char *k, int32_t *v) { int i = find(f, k, false); if (i < 0 || f->e[i].kind != 1) return false; *v = f->e[i].i; return true; }
bool AMediaFormat_getBuffer(AMediaFormat *f, const char *k, void **d, size_t *n) { int i = find(f, k, false); if (i < 0 || f->e[i].kind != 3) return false; *d = f->e[i].buf; *n = f->e[i].size; return true; }
const char *AMediaFormat_toString(AMediaFormat *f) { (void)f; return "{fake}"; }

/* ---- layout ---- */
typedef struct { int color, stride, slice, coded_h, bps; size_t y_off, u_off, v_off; int u_col, v_col, u_row, v_row; size_t size; bool image_data; } Layout;

static Layout make_layout(int w, int h)
{
    Layout l = {0};
    const char *name = layout();
    l.coded_h = align(h, 16);
    l.stride = align(w, 128);
    l.slice = align(l.coded_h, 32);
    l.bps = 1;
    if (!strcmp(name, "i420")) {
        l.color = 19;
        l.u_off = (size_t)l.stride * l.slice; l.u_col = 1; l.u_row = l.stride / 2;
        l.v_off = l.u_off + (size_t)(l.stride / 2) * (l.slice / 2); l.v_col = 1; l.v_row = l.stride / 2;
        l.size = l.v_off + (size_t)(l.stride / 2) * (l.slice / 2);
    } else if (!strcmp(name, "imagedata")) {
        l.color = 0x7F420888; l.image_data = true;
        /* planar, V plane first, then U, with an odd gap to defeat guessing */
        l.v_off = (size_t)l.stride * l.slice + 512; l.v_col = 1; l.v_row = l.stride / 2;
        l.u_off = l.v_off + (size_t)(l.stride / 2) * (l.slice / 2) + 256; l.u_col = 1; l.u_row = l.stride / 2;
        l.size = l.u_off + (size_t)(l.stride / 2) * (l.slice / 2);
    } else if (!strcmp(name, "p010")) {
        l.color = 54; l.bps = 2;
        l.stride = align(w * 2, 256);
        l.u_off = (size_t)l.stride * l.slice; l.u_col = 4; l.u_row = l.stride;
        l.v_off = l.u_off + 2; l.v_col = 4; l.v_row = l.stride;
        l.size = l.u_off + (size_t)l.stride * (l.slice / 2);
    } else {
        size_t y = (size_t)l.stride * l.slice;
        l.color = 21;
        if (!strcmp(name, "qcom32m")) { l.color = 0x7FA30C04; y = (y + 4095) & ~(size_t)4095; l.slice = align(l.coded_h, 32) + 0; }
        l.u_off = y; l.u_col = 2; l.u_row = l.stride;
        l.v_off = y + 1; l.v_col = 2; l.v_row = l.stride;
        l.size = y + (size_t)l.stride * (l.slice / 2);
    }
    return l;
}

/* ---- AMediaCodec ---- */
AMediaCodec *AMediaCodec_createDecoderByType(const char *mime)
{
    const char *name = NULL;
    if (!strcmp(mime, "video/avc")) name = "c2.qti.avc.decoder";
    else if (!strcmp(mime, "video/hevc")) name = "c2.android.hevc.decoder";
    if (!name) return NULL;
    AMediaCodec *c = calloc(1, sizeof(*c));
    snprintf(c->name, sizeof(c->name), "%s", name);
    return c;
}
media_status_t AMediaCodec_getName(AMediaCodec *c, char **out) { *out = strdup(c->name); return 0; }
void AMediaCodec_releaseName(AMediaCodec *c, char *n) { (void)c; free(n); }
media_status_t AMediaCodec_delete(AMediaCodec *c)
{
    for (int i = 0; i < SLOTS; i++) free(c->in[i]);
    free(c->out); free(c);
    return 0;
}
media_status_t AMediaCodec_configure(AMediaCodec *c, const AMediaFormat *f, void *s, void *cr, uint32_t fl)
{
    (void)s; (void)cr; (void)fl;
    int32_t w = 0, h = 0, max_input = 1 << 20;
    if (!AMediaFormat_getInt32((AMediaFormat *)f, "width", &w) || !AMediaFormat_getInt32((AMediaFormat *)f, "height", &h)) return -10000;
    AMediaFormat_getInt32((AMediaFormat *)f, "max-input-size", &max_input);
    c->width = w; c->height = h; c->max_input = max_input;
    for (int i = 0; i < SLOTS; i++) c->in[i] = malloc(max_input);
    return 0;
}
media_status_t AMediaCodec_start(AMediaCodec *c) { (void)c; return 0; }
media_status_t AMediaCodec_stop(AMediaCodec *c) { (void)c; return 0; }
media_status_t AMediaCodec_flush(AMediaCodec *c)
{
    c->npending = 0; c->eos_in = c->eos_out = false;
    for (int i = 0; i < SLOTS; i++) c->in_busy[i] = false;
    c->out_busy = false;
    return 0;
}
ssize_t AMediaCodec_dequeueInputBuffer(AMediaCodec *c, int64_t t)
{
    (void)t;
    if (c->eos_in || c->npending >= SLOTS) return -1; /* full: caller must drain output */
    for (int i = 0; i < SLOTS; i++) if (!c->in_busy[i]) { c->in_busy[i] = true; return i; }
    return -1;
}
uint8_t *AMediaCodec_getInputBuffer(AMediaCodec *c, size_t i, size_t *size) { *size = c->max_input; return c->in[i]; }
media_status_t AMediaCodec_queueInputBuffer(AMediaCodec *c, size_t i, off_t o, size_t n, uint64_t pts, uint32_t flags)
{
    (void)o;
    c->in_busy[i] = false;
    if (flags & 4) { c->eos_in = true; return 0; }
    if (n == 0) return 0; /* empty buffer (dropped access unit) */
    c->pending[c->npending++] = (int64_t)pts;
    return 0;
}
ssize_t AMediaCodec_dequeueOutputBuffer(AMediaCodec *c, AMediaCodecBufferInfo *info, int64_t t)
{
    (void)t;
    if (c->out_busy) return -1;
    if (!c->format_reported && c->npending) { c->format_reported = true; return -2; }
    if (c->npending > LATENCY || (c->eos_in && c->npending)) {
        const Layout l = make_layout(c->width, c->height);
        const int64_t pts = c->pending[0];
        memmove(c->pending, c->pending + 1, sizeof(c->pending[0]) * --c->npending);
        free(c->out);
        c->out_size = l.size; c->out = malloc(l.size); memset(c->out, 0xEE, l.size);
        for (int y = 0; y < c->height; y++) for (int x = 0; x < c->width; x++) {
            const uint8_t v = (uint8_t)(pts * 7 + x);
            if (l.bps == 2) { c->out[(size_t)y * l.stride + x * 2] = 0; c->out[(size_t)y * l.stride + x * 2 + 1] = v; }
            else c->out[(size_t)y * l.stride + x] = v;
        }
        for (int y = 0; y < c->height / 2; y++) for (int x = 0; x < c->width / 2; x++) {
            uint8_t *u = c->out + l.u_off + (size_t)y * l.u_row + (size_t)x * l.u_col;
            uint8_t *v = c->out + l.v_off + (size_t)y * l.v_row + (size_t)x * l.v_col;
            if (l.bps == 2) { u[0] = 0; u[1] = (uint8_t)(pts * 3); v[0] = 0; v[1] = (uint8_t)(pts * 5); }
            else { *u = (uint8_t)(pts * 3); *v = (uint8_t)(pts * 5); }
        }
        info->offset = 0; info->size = (int32_t)l.size; info->presentationTimeUs = pts; info->flags = 0;
        c->out_busy = true;
        return 0;
    }
    if (c->eos_in && !c->eos_out) {
        c->eos_out = true;
        info->offset = 0; info->size = 0; info->presentationTimeUs = 0; info->flags = 4;
        c->out_busy = true;
        return 0;
    }
    return -1;
}
uint8_t *AMediaCodec_getOutputBuffer(AMediaCodec *c, size_t i, size_t *size) { (void)i; *size = c->out_size; return c->out; }
media_status_t AMediaCodec_releaseOutputBuffer(AMediaCodec *c, size_t i, bool render) { (void)i; (void)render; c->out_busy = false; return 0; }

typedef struct {
    uint32_t mType, mNumPlanes, mWidth, mHeight, mBitDepth, mBitDepthAllocated;
    struct { uint32_t mOffset; int32_t mColInc, mRowInc; uint32_t mHorizSubsampling, mVertSubsampling; } mPlane[4];
} MediaImage2;

AMediaFormat *AMediaCodec_getOutputFormat(AMediaCodec *c)
{
    const Layout l = make_layout(c->width, c->height);
    AMediaFormat *f = AMediaFormat_new();
    AMediaFormat_setString(f, "mime", "video/raw");
    AMediaFormat_setInt32(f, "width", c->width);
    AMediaFormat_setInt32(f, "height", l.coded_h);
    AMediaFormat_setInt32(f, "color-format", l.color);
    AMediaFormat_setInt32(f, "stride", l.stride);
    AMediaFormat_setInt32(f, "slice-height", l.slice);
    AMediaFormat_setInt32(f, "crop-left", 0);
    AMediaFormat_setInt32(f, "crop-top", 0);
    AMediaFormat_setInt32(f, "crop-right", c->width - 1);
    AMediaFormat_setInt32(f, "crop-bottom", c->height - 1);
    if (l.image_data) {
        MediaImage2 m = {1, 3, (uint32_t)c->width, (uint32_t)l.coded_h, 8, 8, {{0}}};
        m.mPlane[0].mOffset = 0; m.mPlane[0].mColInc = 1; m.mPlane[0].mRowInc = l.stride;
        m.mPlane[0].mHorizSubsampling = 1; m.mPlane[0].mVertSubsampling = 1;
        m.mPlane[1].mOffset = (uint32_t)l.u_off; m.mPlane[1].mColInc = l.u_col; m.mPlane[1].mRowInc = l.u_row;
        m.mPlane[1].mHorizSubsampling = 2; m.mPlane[1].mVertSubsampling = 2;
        m.mPlane[2].mOffset = (uint32_t)l.v_off; m.mPlane[2].mColInc = l.v_col; m.mPlane[2].mRowInc = l.v_row;
        m.mPlane[2].mHorizSubsampling = 2; m.mPlane[2].mVertSubsampling = 2;
        AMediaFormat_setBuffer(f, "image-data", &m, sizeof(m));
    }
    return f;
}
