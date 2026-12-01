/*
 * vnnamc: GStreamer video decoders backed by Android hardware MediaCodec (NDK API).
 *
 * Wine's media stack (winegstreamer: DirectShow, Media Foundation, WM reader) picks
 * GStreamer decoders by rank, so registering these elements above gst-libav makes
 * Wine decode H.264/HEVC/VP8/VP9/AV1/MPEG-4/MPEG-2 in hardware without a Wine change.
 *
 * - No JNI: works in plain native processes (Wine), like FFmpeg's NDK MediaCodec path.
 * - libmediandk.so is dlopen()ed, so the plugin loads (and registers nothing) where it
 *   is unavailable. VNN_MEDIANDK overrides the library path (host tests use a fake).
 * - Only hardware decoders are registered: each MIME type is probed and Google's
 *   software codecs (c2.android.*, OMX.google.*) are rejected; gst-libav is better.
 * - Synchronous GstVideoDecoder: input is queued with the frame number as timestamp,
 *   outputs are polled and matched back by that number (handles B-frame reordering).
 *   drain()/finish() send EOS to the codec and collect every pending frame, which
 *   wg_transform relies on.
 * - ByteBuffer output; planes are copied to NV12 using MediaImage2 ("image-data") when
 *   present, else color-format/stride/slice-height (incl. Qualcomm 32m alignment).
 */
#include <gst/gst.h>
#include <gst/video/video.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <stdint.h>
#include <string.h>

GST_DEBUG_CATEGORY_STATIC(vnnamc_debug);
#define GST_CAT_DEFAULT vnnamc_debug

/* ---- Minimal NDK media declarations (resolved with dlsym) ---- */
typedef struct AMediaCodec AMediaCodec;
typedef struct AMediaFormat AMediaFormat;
typedef int32_t media_status_t;
typedef struct {
    int32_t offset;
    int32_t size;
    int64_t presentationTimeUs;
    uint32_t flags;
} AMediaCodecBufferInfo;

#define AMC_FLAG_CODEC_CONFIG 2
#define AMC_FLAG_END_OF_STREAM 4
#define AMC_INFO_TRY_AGAIN_LATER (-1)
#define AMC_INFO_OUTPUT_FORMAT_CHANGED (-2)
#define AMC_INFO_OUTPUT_BUFFERS_CHANGED (-3)

#define COLOR_FormatYUV420Planar 19
#define COLOR_FormatYUV420SemiPlanar 21
#define COLOR_FormatYUVP010 54
#define COLOR_FormatYUV420Flexible 0x7F420888
#define COLOR_QCOM_FormatYUV420SemiPlanar 0x7FA30C00
#define COLOR_QCOM_FormatYUV420SemiPlanar32m 0x7FA30C04

static struct {
    gboolean loaded;
    AMediaCodec *(*createDecoderByType)(const char *);
    media_status_t (*delete_)(AMediaCodec *);
    media_status_t (*configure)(AMediaCodec *, const AMediaFormat *, void *, void *, uint32_t);
    media_status_t (*start)(AMediaCodec *);
    media_status_t (*stop)(AMediaCodec *);
    media_status_t (*flush)(AMediaCodec *);
    ssize_t (*dequeueInputBuffer)(AMediaCodec *, int64_t);
    uint8_t *(*getInputBuffer)(AMediaCodec *, size_t, size_t *);
    media_status_t (*queueInputBuffer)(AMediaCodec *, size_t, off_t, size_t, uint64_t, uint32_t);
    ssize_t (*dequeueOutputBuffer)(AMediaCodec *, AMediaCodecBufferInfo *, int64_t);
    uint8_t *(*getOutputBuffer)(AMediaCodec *, size_t, size_t *);
    media_status_t (*releaseOutputBuffer)(AMediaCodec *, size_t, bool);
    AMediaFormat *(*getOutputFormat)(AMediaCodec *);
    media_status_t (*getName)(AMediaCodec *, char **);
    void (*releaseName)(AMediaCodec *, char *);
    AMediaFormat *(*formatNew)(void);
    media_status_t (*formatDelete)(AMediaFormat *);
    void (*formatSetString)(AMediaFormat *, const char *, const char *);
    void (*formatSetInt32)(AMediaFormat *, const char *, int32_t);
    void (*formatSetBuffer)(AMediaFormat *, const char *, const void *, size_t);
    bool (*formatGetInt32)(AMediaFormat *, const char *, int32_t *);
    bool (*formatGetBuffer)(AMediaFormat *, const char *, void **, size_t *);
    const char *(*formatToString)(AMediaFormat *);
} ndk;

static gboolean ndk_load(void)
{
    static gsize once = 0;
    if (g_once_init_enter(&once)) {
        const char *path = g_getenv("VNN_MEDIANDK");
        void *lib = dlopen(path && *path ? path : "libmediandk.so", RTLD_NOW | RTLD_LOCAL);
        gboolean ok = lib != NULL;
#define SYM(field, name) do { if (ok && !(*(void **)&ndk.field = dlsym(lib, name))) { \
            GST_WARNING("missing %s", name); ok = FALSE; } } while (0)
#define OPT(field, name) do { if (lib) *(void **)&ndk.field = dlsym(lib, name); } while (0)
        if (!lib) GST_INFO("libmediandk unavailable: %s", dlerror());
        SYM(createDecoderByType, "AMediaCodec_createDecoderByType");
        SYM(delete_, "AMediaCodec_delete");
        SYM(configure, "AMediaCodec_configure");
        SYM(start, "AMediaCodec_start");
        SYM(stop, "AMediaCodec_stop");
        SYM(flush, "AMediaCodec_flush");
        SYM(dequeueInputBuffer, "AMediaCodec_dequeueInputBuffer");
        SYM(getInputBuffer, "AMediaCodec_getInputBuffer");
        SYM(queueInputBuffer, "AMediaCodec_queueInputBuffer");
        SYM(dequeueOutputBuffer, "AMediaCodec_dequeueOutputBuffer");
        SYM(getOutputBuffer, "AMediaCodec_getOutputBuffer");
        SYM(releaseOutputBuffer, "AMediaCodec_releaseOutputBuffer");
        SYM(getOutputFormat, "AMediaCodec_getOutputFormat");
        OPT(getName, "AMediaCodec_getName");
        OPT(releaseName, "AMediaCodec_releaseName");
        SYM(formatNew, "AMediaFormat_new");
        SYM(formatDelete, "AMediaFormat_delete");
        SYM(formatSetString, "AMediaFormat_setString");
        SYM(formatSetInt32, "AMediaFormat_setInt32");
        SYM(formatSetBuffer, "AMediaFormat_setBuffer");
        SYM(formatGetInt32, "AMediaFormat_getInt32");
        SYM(formatGetBuffer, "AMediaFormat_getBuffer");
        SYM(formatToString, "AMediaFormat_toString");
#undef SYM
#undef OPT
        ndk.loaded = ok;
        g_once_init_leave(&once, 1);
    }
    return ndk.loaded;
}

/* ---- Codec table ---- */
typedef struct {
    const char *element;   /* element name suffix */
    const char *mime;      /* MediaCodec MIME type */
    const char *caps;      /* sink caps */
    const char *long_name;
    gboolean codec_data_as_csd; /* pass caps codec_data as csd-0 */
} VnnCodec;

static const VnnCodec codecs[] = {
    {"h264", "video/avc", "video/x-h264, stream-format=(string)byte-stream, alignment=(string)au",
     "H.264", FALSE},
    {"h265", "video/hevc", "video/x-h265, stream-format=(string)byte-stream, alignment=(string)au",
     "H.265", FALSE},
    {"vp8", "video/x-vnd.on2.vp8", "video/x-vp8", "VP8", FALSE},
    {"vp9", "video/x-vnd.on2.vp9", "video/x-vp9", "VP9", FALSE},
    {"av1", "video/av01", "video/x-av1, stream-format=(string)obu-stream, alignment=(string)tu",
     "AV1", FALSE},
    {"mpeg4", "video/mp4v-es", "video/mpeg, mpegversion=(int)4, systemstream=(boolean)false",
     "MPEG-4 Part 2", TRUE},
    {"mpeg2", "video/mpeg2", "video/mpeg, mpegversion=(int)2, systemstream=(boolean)false, parsed=(boolean)true",
     "MPEG-2", FALSE},
};

/* ---- Element ---- */
typedef struct {
    int color_format;
    int width, height;          /* coded size */
    int stride, slice_height;
    int crop_left, crop_top, crop_right, crop_bottom;
    /* plane description (from MediaImage2 or derived) */
    int planes;
    int bytes_per_sample;       /* 1 = 8-bit, 2 = 16-bit containers (P010) */
    struct { int offset, col_inc, row_inc; } plane[3]; /* Y, U, V */
} VnnLayout;

typedef struct {
    GstVideoDecoder parent;
    const VnnCodec *codec;
    AMediaCodec *mc;
    gboolean started, eos_sent, have_layout;
    VnnLayout layout;
    GstVideoCodecState *input_state;
    int out_width, out_height;
    gboolean negotiated;
} GstVnnAmcDec;

typedef struct {
    GstVideoDecoderClass parent_class;
    const VnnCodec *codec;
} GstVnnAmcDecClass;

#define VNN_DEC(obj) ((GstVnnAmcDec *)(obj))
#define VNN_DEC_GET_CLASS(obj) ((GstVnnAmcDecClass *)G_OBJECT_GET_CLASS(obj))

static GstElementClass *parent_class = NULL;

static void vnn_release_codec(GstVnnAmcDec *self)
{
    if (!self->mc) return;
    if (self->started) ndk.stop(self->mc);
    ndk.delete_(self->mc);
    self->mc = NULL;
    self->started = FALSE;
    self->eos_sent = FALSE;
    self->have_layout = FALSE;
}

static gboolean vnn_open(GstVideoDecoder *decoder)
{
    (void)decoder;
    return ndk_load();
}

static gboolean vnn_close(GstVideoDecoder *decoder)
{
    vnn_release_codec(VNN_DEC(decoder));
    return TRUE;
}

static gboolean vnn_stop(GstVideoDecoder *decoder)
{
    GstVnnAmcDec *self = VNN_DEC(decoder);
    vnn_release_codec(self);
    g_clear_pointer(&self->input_state, gst_video_codec_state_unref);
    return TRUE;
}

static gboolean vnn_get_int(AMediaFormat *format, const char *key, int *value)
{
    int32_t v;
    if (!ndk.formatGetInt32(format, key, &v)) return FALSE;
    *value = v;
    return TRUE;
}

/* MediaImage2 (frameworks/native/headers/media_plugin/media/hardware/VideoAPI.h) */
typedef struct {
    uint32_t mType, mNumPlanes, mWidth, mHeight, mBitDepth, mBitDepthAllocated;
    struct { uint32_t mOffset; int32_t mColInc, mRowInc; uint32_t mHorizSubsampling, mVertSubsampling; } mPlane[4];
} VnnMediaImage2;

static gboolean vnn_read_layout(GstVnnAmcDec *self, AMediaFormat *format)
{
    VnnLayout l = {0};
    void *data = NULL;
    size_t size = 0;

    if (!vnn_get_int(format, "width", &l.width) || !vnn_get_int(format, "height", &l.height)) {
        GST_ERROR_OBJECT(self, "output format without size: %s", ndk.formatToString(format));
        return FALSE;
    }
    l.color_format = COLOR_FormatYUV420SemiPlanar;
    vnn_get_int(format, "color-format", &l.color_format);
    l.stride = l.width;
    vnn_get_int(format, "stride", &l.stride);
    l.slice_height = l.height;
    vnn_get_int(format, "slice-height", &l.slice_height);
    if (l.stride < l.width) l.stride = l.width;
    if (l.slice_height < l.height) l.slice_height = l.height;
    l.crop_left = 0; l.crop_top = 0; l.crop_right = l.width - 1; l.crop_bottom = l.height - 1;
    vnn_get_int(format, "crop-left", &l.crop_left);
    vnn_get_int(format, "crop-top", &l.crop_top);
    vnn_get_int(format, "crop-right", &l.crop_right);
    vnn_get_int(format, "crop-bottom", &l.crop_bottom);
    if (l.crop_left < 0 || l.crop_top < 0 || l.crop_right < l.crop_left || l.crop_bottom < l.crop_top ||
            l.crop_right >= l.width || l.crop_bottom >= l.height) {
        l.crop_left = l.crop_top = 0; l.crop_right = l.width - 1; l.crop_bottom = l.height - 1;
    }
    l.bytes_per_sample = l.color_format == COLOR_FormatYUVP010 ? 2 : 1;

    if (ndk.formatGetBuffer(format, "image-data", &data, &size) && data && size >= sizeof(VnnMediaImage2)) {
        const VnnMediaImage2 *image = data;
        /* MEDIA_IMAGE_TYPE_YUV == 1, three planes, 4:2:0 */
        if (image->mType == 1 && image->mNumPlanes == 3 && image->mPlane[1].mHorizSubsampling == 2 &&
                image->mPlane[1].mVertSubsampling == 2) {
            l.planes = 3;
            l.bytes_per_sample = image->mBitDepthAllocated > 8 ? 2 : 1;
            for (int i = 0; i < 3; i++) {
                l.plane[i].offset = image->mPlane[i].mOffset;
                l.plane[i].col_inc = image->mPlane[i].mColInc;
                l.plane[i].row_inc = image->mPlane[i].mRowInc;
            }
            GST_INFO_OBJECT(self, "MediaImage2 layout: Y %d/%d/%d U %d/%d/%d V %d/%d/%d, %u-bit",
                    l.plane[0].offset, l.plane[0].col_inc, l.plane[0].row_inc,
                    l.plane[1].offset, l.plane[1].col_inc, l.plane[1].row_inc,
                    l.plane[2].offset, l.plane[2].col_inc, l.plane[2].row_inc, image->mBitDepthAllocated);
        }
    }
    if (!l.planes) {
        const int bps = l.bytes_per_sample;
        int y_size = l.stride * l.slice_height;
        l.planes = 3;
        l.plane[0].offset = 0; l.plane[0].col_inc = bps; l.plane[0].row_inc = l.stride;
        switch (l.color_format) {
        case COLOR_FormatYUV420Planar:
            l.plane[1].offset = y_size; l.plane[1].col_inc = 1; l.plane[1].row_inc = l.stride / 2;
            l.plane[2].offset = y_size + (l.stride / 2) * (l.slice_height / 2);
            l.plane[2].col_inc = 1; l.plane[2].row_inc = l.stride / 2;
            break;
        case COLOR_QCOM_FormatYUV420SemiPlanar32m:
            /* Qualcomm VENUS NV12: chroma plane starts on a 4 KiB boundary. */
            y_size = (y_size + 4095) & ~4095;
            /* fall through */
        default: /* NV12-like semi-planar: 21, flexible, QCOM semi-planar, P010 */
            l.plane[1].offset = y_size; l.plane[1].col_inc = 2 * bps; l.plane[1].row_inc = l.stride;
            l.plane[2].offset = y_size + bps; l.plane[2].col_inc = 2 * bps; l.plane[2].row_inc = l.stride;
            if (bps == 2) { l.plane[0].row_inc = l.stride; } /* stride is in bytes */
            break;
        }
    }
    self->layout = l;
    self->have_layout = TRUE;
    GST_INFO_OBJECT(self, "output: color-format %#x %dx%d stride %d slice %d crop %d,%d-%d,%d",
            l.color_format, l.width, l.height, l.stride, l.slice_height,
            l.crop_left, l.crop_top, l.crop_right, l.crop_bottom);
    return TRUE;
}

static gboolean vnn_update_output_state(GstVnnAmcDec *self)
{
    GstVideoDecoder *decoder = GST_VIDEO_DECODER(self);
    const int width = self->layout.crop_right - self->layout.crop_left + 1;
    const int height = self->layout.crop_bottom - self->layout.crop_top + 1;
    GstVideoCodecState *state;

    if (self->negotiated && width == self->out_width && height == self->out_height) return TRUE;
    state = gst_video_decoder_set_output_state(decoder, GST_VIDEO_FORMAT_NV12, width, height, self->input_state);
    gst_video_codec_state_unref(state);
    self->out_width = width;
    self->out_height = height;
    self->negotiated = gst_video_decoder_negotiate(decoder);
    return self->negotiated;
}

static inline uint8_t vnn_sample(const uint8_t *p, int bps)
{
    /* 16-bit containers (P010) hold the value in the upper bits. */
    return bps == 2 ? p[1] : p[0];
}

/* Copy the cropped picture from the codec buffer into an NV12 GstVideoFrame. */
static gboolean vnn_copy_frame(GstVnnAmcDec *self, const uint8_t *src, size_t src_size, GstVideoFrame *frame)
{
    const VnnLayout *l = &self->layout;
    const int w = GST_VIDEO_FRAME_WIDTH(frame), h = GST_VIDEO_FRAME_HEIGHT(frame);
    const int bps = l->bytes_per_sample;
    uint8_t *dst_y = GST_VIDEO_FRAME_PLANE_DATA(frame, 0);
    uint8_t *dst_uv = GST_VIDEO_FRAME_PLANE_DATA(frame, 1);
    const int dst_y_stride = GST_VIDEO_FRAME_PLANE_STRIDE(frame, 0);
    const int dst_uv_stride = GST_VIDEO_FRAME_PLANE_STRIDE(frame, 1);
    const int cw = (w + 1) / 2, ch = (h + 1) / 2;
    const int x0 = l->crop_left, y0 = l->crop_top;

    /* Bounds: last byte touched of each plane must be inside the buffer. */
    for (int p = 0; p < 3; p++) {
        const int rows = p ? ch : h, cols = p ? cw : w;
        const int px = p ? x0 / 2 : x0, py = p ? y0 / 2 : y0;
        const int64_t last = (int64_t)l->plane[p].offset + (int64_t)(py + rows - 1) * l->plane[p].row_inc +
                (int64_t)(px + cols - 1) * l->plane[p].col_inc + bps - 1;
        const int64_t first = (int64_t)l->plane[p].offset + (int64_t)py * l->plane[p].row_inc +
                (int64_t)px * l->plane[p].col_inc;
        if (first < 0 || last >= (int64_t)src_size) {
            GST_ERROR_OBJECT(self, "plane %d outside output buffer (%" G_GINT64_FORMAT " >= %zu)", p, last, src_size);
            return FALSE;
        }
    }

    for (int y = 0; y < h; y++) {
        const uint8_t *row = src + l->plane[0].offset + (size_t)(y0 + y) * l->plane[0].row_inc + (size_t)x0 * l->plane[0].col_inc;
        uint8_t *out = dst_y + (size_t)y * dst_y_stride;
        if (l->plane[0].col_inc == 1) memcpy(out, row, w);
        else for (int x = 0; x < w; x++) out[x] = vnn_sample(row + (size_t)x * l->plane[0].col_inc, bps);
    }
    const gboolean nv12 = bps == 1 && l->plane[1].col_inc == 2 && l->plane[2].col_inc == 2 &&
            l->plane[2].offset == l->plane[1].offset + 1 && l->plane[1].row_inc == l->plane[2].row_inc;
    for (int y = 0; y < ch; y++) {
        uint8_t *out = dst_uv + (size_t)y * dst_uv_stride;
        const size_t ry = (size_t)(y0 / 2 + y);
        if (nv12) {
            memcpy(out, src + l->plane[1].offset + ry * l->plane[1].row_inc + (size_t)(x0 / 2) * 2, (size_t)cw * 2);
            continue;
        }
        const uint8_t *u = src + l->plane[1].offset + ry * l->plane[1].row_inc + (size_t)(x0 / 2) * l->plane[1].col_inc;
        const uint8_t *v = src + l->plane[2].offset + ry * l->plane[2].row_inc + (size_t)(x0 / 2) * l->plane[2].col_inc;
        for (int x = 0; x < cw; x++) {
            out[2 * x] = vnn_sample(u + (size_t)x * l->plane[1].col_inc, bps);
            out[2 * x + 1] = vnn_sample(v + (size_t)x * l->plane[2].col_inc, bps);
        }
    }
    return TRUE;
}

/* Release frames that the codec will never return (dropped/corrupt input). */
static void vnn_release_stale_frames(GstVnnAmcDec *self, guint32 finished)
{
    GList *frames = gst_video_decoder_get_frames(GST_VIDEO_DECODER(self));
    for (GList *l = frames; l; l = l->next) {
        GstVideoCodecFrame *frame = l->data;
        if (frame->system_frame_number + 32 < finished) {
            GST_DEBUG_OBJECT(self, "releasing stale frame %u", frame->system_frame_number);
            gst_video_decoder_release_frame(GST_VIDEO_DECODER(self), gst_video_codec_frame_ref(frame));
        }
    }
    g_list_free_full(frames, (GDestroyNotify)gst_video_codec_frame_unref);
}

/* Dequeue at most one output event. Returns TRUE when something was consumed. */
static gboolean vnn_poll_output(GstVnnAmcDec *self, int64_t timeout_us, GstFlowReturn *flow, gboolean *eos)
{
    GstVideoDecoder *decoder = GST_VIDEO_DECODER(self);
    AMediaCodecBufferInfo info;
    ssize_t index = ndk.dequeueOutputBuffer(self->mc, &info, timeout_us);

    if (index == AMC_INFO_TRY_AGAIN_LATER) return FALSE;
    if (index == AMC_INFO_OUTPUT_BUFFERS_CHANGED) return TRUE;
    if (index == AMC_INFO_OUTPUT_FORMAT_CHANGED) {
        AMediaFormat *format = ndk.getOutputFormat(self->mc);
        gboolean ok = format && vnn_read_layout(self, format);
        if (format) ndk.formatDelete(format);
        if (!ok || !vnn_update_output_state(self)) *flow = GST_FLOW_NOT_NEGOTIATED;
        return TRUE;
    }
    if (index < 0) {
        GST_ELEMENT_ERROR(self, STREAM, DECODE, (NULL), ("dequeueOutputBuffer failed: %zd", index));
        *flow = GST_FLOW_ERROR;
        return TRUE;
    }

    if (info.flags & AMC_FLAG_END_OF_STREAM) *eos = TRUE;
    if (info.size > 0 && !(info.flags & AMC_FLAG_CODEC_CONFIG)) {
        GstVideoCodecFrame *frame = gst_video_decoder_get_frame(decoder, (int)info.presentationTimeUs);
        if (!frame) {
            GST_WARNING_OBJECT(self, "no frame for output %" G_GINT64_FORMAT, (gint64)info.presentationTimeUs);
        } else {
            size_t capacity = 0;
            uint8_t *data = ndk.getOutputBuffer(self->mc, index, &capacity);
            GstFlowReturn ret = GST_FLOW_ERROR;
            if (!self->have_layout) {
                AMediaFormat *format = ndk.getOutputFormat(self->mc);
                if (format) { vnn_read_layout(self, format); ndk.formatDelete(format); }
                if (!self->have_layout || !vnn_update_output_state(self)) { *flow = GST_FLOW_NOT_NEGOTIATED; }
            }
            if (*flow == GST_FLOW_OK && data &&
                    (ret = gst_video_decoder_allocate_output_frame(decoder, frame)) == GST_FLOW_OK) {
                GstVideoFrame vframe;
                GstVideoCodecState *state = gst_video_decoder_get_output_state(decoder);
                gboolean copied = FALSE;
                const size_t limit = MIN((size_t)info.offset + (size_t)info.size, capacity);
                if (gst_video_frame_map(&vframe, &state->info, frame->output_buffer, GST_MAP_WRITE)) {
                    copied = info.offset >= 0 && (size_t)info.offset < limit &&
                            vnn_copy_frame(self, data + info.offset, limit - info.offset, &vframe);
                    gst_video_frame_unmap(&vframe);
                }
                gst_video_codec_state_unref(state);
                ndk.releaseOutputBuffer(self->mc, index, false);
                index = -1;
                if (copied) *flow = gst_video_decoder_finish_frame(decoder, frame);
                else { gst_video_decoder_drop_frame(decoder, frame); }
                vnn_release_stale_frames(self, (guint32)info.presentationTimeUs);
            } else {
                if (*flow == GST_FLOW_OK) *flow = ret;
                gst_video_decoder_drop_frame(decoder, frame);
            }
        }
    }
    if (index >= 0) ndk.releaseOutputBuffer(self->mc, index, false);
    return TRUE;
}

static GstFlowReturn vnn_drain_outputs(GstVnnAmcDec *self, int64_t timeout_us)
{
    GstFlowReturn flow = GST_FLOW_OK;
    gboolean eos = FALSE;
    while (flow == GST_FLOW_OK && vnn_poll_output(self, timeout_us, &flow, &eos) && !eos) ;
    return flow;
}

static gboolean vnn_create_codec(GstVnnAmcDec *self, GstVideoCodecState *state)
{
    const VnnCodec *codec = self->codec;
    GstStructure *s = gst_caps_get_structure(state->caps, 0);
    int width = GST_VIDEO_INFO_WIDTH(&state->info), height = GST_VIDEO_INFO_HEIGHT(&state->info);
    AMediaFormat *format;
    media_status_t status;

    if (width <= 0 || height <= 0) {
        gst_structure_get_int(s, "width", &width);
        gst_structure_get_int(s, "height", &height);
    }
    if (width <= 0 || height <= 0) { width = 1920; height = 1080; }

    if (!(self->mc = ndk.createDecoderByType(codec->mime))) {
        GST_ERROR_OBJECT(self, "no decoder for %s", codec->mime);
        return FALSE;
    }
    format = ndk.formatNew();
    ndk.formatSetString(format, "mime", codec->mime);
    ndk.formatSetInt32(format, "width", width);
    ndk.formatSetInt32(format, "height", height);
    ndk.formatSetInt32(format, "color-format", COLOR_FormatYUV420Flexible);
    ndk.formatSetInt32(format, "max-input-size", MAX(width * height * 3 / 2, 2 * 1024 * 1024));
    if (codec->codec_data_as_csd && state->codec_data) {
        GstMapInfo map;
        if (gst_buffer_map(state->codec_data, &map, GST_MAP_READ)) {
            ndk.formatSetBuffer(format, "csd-0", map.data, map.size);
            gst_buffer_unmap(state->codec_data, &map);
        }
    }
    status = ndk.configure(self->mc, format, NULL, NULL, 0);
    GST_INFO_OBJECT(self, "configure %s %dx%d: %d", codec->mime, width, height, status);
    ndk.formatDelete(format);
    if (status || (status = ndk.start(self->mc))) {
        GST_ERROR_OBJECT(self, "configure/start failed: %d", status);
        ndk.delete_(self->mc);
        self->mc = NULL;
        return FALSE;
    }
    self->started = TRUE;
    self->eos_sent = FALSE;
    self->have_layout = FALSE;
    self->negotiated = FALSE;
    return TRUE;
}

static gboolean vnn_set_format(GstVideoDecoder *decoder, GstVideoCodecState *state)
{
    GstVnnAmcDec *self = VNN_DEC(decoder);

    if (self->mc) {
        /* New caps (resolution/profile change): finish pending frames, then restart. */
        vnn_drain_outputs(self, 0);
        vnn_release_codec(self);
    }
    g_clear_pointer(&self->input_state, gst_video_codec_state_unref);
    self->input_state = gst_video_codec_state_ref(state);
    self->out_width = self->out_height = 0;
    return vnn_create_codec(self, state);
}

static GstFlowReturn vnn_handle_frame(GstVideoDecoder *decoder, GstVideoCodecFrame *frame)
{
    GstVnnAmcDec *self = VNN_DEC(decoder);
    GstFlowReturn flow = GST_FLOW_OK;
    GstMapInfo map;
    gint64 deadline = g_get_monotonic_time() + 2 * G_USEC_PER_SEC;

    if (!self->mc && !(self->input_state && vnn_create_codec(self, self->input_state))) {
        gst_video_decoder_drop_frame(decoder, frame);
        return GST_FLOW_NOT_NEGOTIATED;
    }
    if (!gst_buffer_map(frame->input_buffer, &map, GST_MAP_READ)) {
        gst_video_decoder_drop_frame(decoder, frame);
        return GST_FLOW_ERROR;
    }

    /* Each queued input buffer must hold one whole access unit. */
    gboolean queued = FALSE;
    while (!queued && flow == GST_FLOW_OK) {
        ssize_t index = ndk.dequeueInputBuffer(self->mc, 10000);
        if (index >= 0) {
            size_t capacity = 0;
            uint8_t *input = ndk.getInputBuffer(self->mc, index, &capacity);
            if (!input || capacity < map.size) {
                GST_WARNING_OBJECT(self, "access unit of %zu bytes does not fit input buffer (%zu)", map.size, capacity);
                ndk.queueInputBuffer(self->mc, index, 0, 0, frame->system_frame_number, 0);
                gst_buffer_unmap(frame->input_buffer, &map);
                gst_video_decoder_drop_frame(decoder, frame);
                return GST_FLOW_OK;
            }
            memcpy(input, map.data, map.size);
            if (ndk.queueInputBuffer(self->mc, index, 0, map.size, frame->system_frame_number, 0)) {
                flow = GST_FLOW_ERROR;
                break;
            }
            queued = TRUE;
            continue;
        }
        /* No free input buffer: make room by consuming output. */
        gboolean eos = FALSE;
        vnn_poll_output(self, 5000, &flow, &eos);
        if (flow == GST_FLOW_OK && g_get_monotonic_time() > deadline) {
            GST_ELEMENT_ERROR(self, STREAM, DECODE, (NULL), ("codec stopped accepting input"));
            flow = GST_FLOW_ERROR;
        }
    }
    gst_buffer_unmap(frame->input_buffer, &map);
    gst_video_codec_frame_unref(frame);
    if (flow != GST_FLOW_OK) return flow;
    return vnn_drain_outputs(self, 0);
}

/* Push EOS through the codec and collect every pending frame, then make it reusable. */
static GstFlowReturn vnn_drain(GstVideoDecoder *decoder)
{
    GstVnnAmcDec *self = VNN_DEC(decoder);
    GstFlowReturn flow = GST_FLOW_OK;
    gint64 deadline = g_get_monotonic_time() + 3 * G_USEC_PER_SEC;
    gboolean eos = FALSE;

    if (!self->mc || !self->started) return GST_FLOW_OK;
    {
        /* Nothing pending: skip the EOS/flush cycle (wg_transform drains often). */
        GList *frames = gst_video_decoder_get_frames(decoder);
        const gboolean pending = frames != NULL;
        g_list_free_full(frames, (GDestroyNotify)gst_video_codec_frame_unref);
        if (!pending) return GST_FLOW_OK;
    }
    while (!self->eos_sent && g_get_monotonic_time() < deadline) {
        ssize_t index = ndk.dequeueInputBuffer(self->mc, 10000);
        if (index >= 0) {
            ndk.queueInputBuffer(self->mc, index, 0, 0, 0, AMC_FLAG_END_OF_STREAM);
            self->eos_sent = TRUE;
        } else {
            vnn_poll_output(self, 5000, &flow, &eos);
        }
    }
    while (!eos && flow == GST_FLOW_OK && g_get_monotonic_time() < deadline)
        vnn_poll_output(self, 10000, &flow, &eos);
    if (!eos) GST_WARNING_OBJECT(self, "drain timed out");
    ndk.flush(self->mc);
    self->eos_sent = FALSE;
    return flow;
}

static GstFlowReturn vnn_finish(GstVideoDecoder *decoder)
{
    return vnn_drain(decoder);
}

static gboolean vnn_flush(GstVideoDecoder *decoder)
{
    GstVnnAmcDec *self = VNN_DEC(decoder);
    if (self->mc && self->started) ndk.flush(self->mc);
    self->eos_sent = FALSE;
    return TRUE;
}

static void vnn_class_init(gpointer klass, gpointer class_data)
{
    const VnnCodec *codec = class_data;
    GstElementClass *element_class = GST_ELEMENT_CLASS(klass);
    GstVideoDecoderClass *decoder_class = GST_VIDEO_DECODER_CLASS(klass);
    GstCaps *sink = gst_caps_from_string(codec->caps);
    GstCaps *src = gst_caps_from_string("video/x-raw, format=(string)NV12");
    gchar *long_name = g_strdup_printf("Android MediaCodec %s hardware decoder", codec->long_name);

    parent_class = g_type_class_peek_parent(klass);
    ((GstVnnAmcDecClass *)klass)->codec = codec;
    gst_element_class_add_pad_template(element_class, gst_pad_template_new("sink", GST_PAD_SINK, GST_PAD_ALWAYS, sink));
    gst_element_class_add_pad_template(element_class, gst_pad_template_new("src", GST_PAD_SRC, GST_PAD_ALWAYS, src));
    gst_caps_unref(sink);
    gst_caps_unref(src);
    gst_element_class_set_metadata(element_class, long_name, "Codec/Decoder/Video/Hardware",
            "Decodes video with the device's hardware MediaCodec (NDK)", "VNnlator");
    g_free(long_name);

    decoder_class->open = vnn_open;
    decoder_class->close = vnn_close;
    decoder_class->stop = vnn_stop;
    decoder_class->set_format = vnn_set_format;
    decoder_class->handle_frame = vnn_handle_frame;
    decoder_class->drain = vnn_drain;
    decoder_class->finish = vnn_finish;
    decoder_class->flush = vnn_flush;
}

static void vnn_init(GTypeInstance *instance, gpointer klass)
{
    GstVnnAmcDec *self = (GstVnnAmcDec *)instance;
    self->codec = ((GstVnnAmcDecClass *)klass)->codec;
    gst_video_decoder_set_packetized(GST_VIDEO_DECODER(self), TRUE);
    gst_video_decoder_set_needs_format(GST_VIDEO_DECODER(self), TRUE);
}

/* Is there a hardware decoder for this MIME type? */
static gboolean vnn_probe(const VnnCodec *codec, gchar **name_out)
{
    AMediaCodec *mc = ndk.createDecoderByType(codec->mime);
    char *name = NULL;
    gboolean hardware;

    if (!mc) return FALSE;
    if (ndk.getName && ndk.getName(mc, &name) == 0 && name) {
        hardware = !g_str_has_prefix(name, "c2.android.") && !g_str_has_prefix(name, "OMX.google.") &&
                !g_str_has_prefix(name, "c2.google.");
        *name_out = g_strdup(name);
        if (ndk.releaseName) ndk.releaseName(mc, name);
    } else {
        hardware = FALSE; /* cannot tell; be conservative */
        *name_out = g_strdup("unknown");
    }
    ndk.delete_(mc);
    return hardware;
}

static gboolean plugin_init(GstPlugin *plugin)
{
    const char *only = g_getenv("VNN_AMC_CODECS"); /* optional comma list, e.g. "h264,h265" */
    guint rank = GST_RANK_PRIMARY + 10; /* above gst-libav (PRIMARY) */
    gboolean any = FALSE;

    GST_DEBUG_CATEGORY_INIT(vnnamc_debug, "vnnamc", 0, "Android MediaCodec hardware video decoders");
    if (!ndk_load()) {
        GST_INFO("libmediandk not available; no decoders registered");
        return TRUE;
    }
    for (guint i = 0; i < G_N_ELEMENTS(codecs); i++) {
        const VnnCodec *codec = &codecs[i];
        gchar *name = NULL, *type_name, *element;
        if (only && *only && !strstr(only, codec->element)) continue;
        if (!vnn_probe(codec, &name)) {
            GST_INFO("%s: %s, not registering", codec->mime, name ? name : "no decoder");
            g_free(name);
            continue;
        }
        GST_INFO("%s: hardware decoder %s", codec->mime, name);
        g_free(name);
        type_name = g_strdup_printf("GstVnnAmcDec_%s", codec->element);
        element = g_strdup_printf("vnnamcdec_%s", codec->element);
        GTypeInfo info = {
            sizeof(GstVnnAmcDecClass), NULL, NULL, vnn_class_init, NULL, codec,
            sizeof(GstVnnAmcDec), 0, vnn_init, NULL,
        };
        GType type = g_type_register_static(GST_TYPE_VIDEO_DECODER, type_name, &info, 0);
        any |= gst_element_register(plugin, element, rank, type);
        g_free(type_name);
        g_free(element);
    }
    (void)any;
    return TRUE;
}

#define PACKAGE "vnnamc" /* GST_PLUGIN_DEFINE uses it as the source module name */
GST_PLUGIN_DEFINE(GST_VERSION_MAJOR, GST_VERSION_MINOR, vnnamc,
        "Android MediaCodec hardware video decoders (NDK)", plugin_init, "1.0", "LGPL", "VNnlator",
        "https://github.com/krulAfryki/VNnlator-Ludashi")
