/*
 * Host test for the vnnamc plugin, run against tests/fake_mediandk.c.
 * Usage: test_vnnamc   (env: GST_PLUGIN_PATH, VNN_MEDIANDK, FAKE_AMC_LAYOUT, GST_REGISTRY)
 */
#include <gst/gst.h>
#include <gst/app/gstappsink.h>
#include <gst/app/gstappsrc.h>
#include <gst/video/video.h>
#include <stdio.h>
#include <stdlib.h>

#define CHECK(cond, ...) do { if (!(cond)) { fprintf(stderr, "FAIL %s:%d: ", __FILE__, __LINE__); \
    fprintf(stderr, __VA_ARGS__); fprintf(stderr, "\n"); exit(1); } } while (0)

static GstElement *pipeline, *src, *dec, *sink;
static guint64 frame_index; /* decoder system_frame_number of the next pushed frame */

static void build(int width, int height)
{
    gchar *caps = g_strdup_printf("video/x-h264, stream-format=(string)byte-stream, alignment=(string)au, "
            "width=(int)%d, height=(int)%d, framerate=(fraction)30/1", width, height);
    pipeline = gst_pipeline_new(NULL);
    src = gst_element_factory_make("appsrc", NULL);
    dec = gst_element_factory_make("vnnamcdec_h264", NULL);
    sink = gst_element_factory_make("appsink", NULL);
    CHECK(dec, "vnnamcdec_h264 not available");
    GstCaps *c = gst_caps_from_string(caps);
    g_object_set(src, "caps", c, "format", GST_FORMAT_TIME, "is-live", FALSE, NULL);
    gst_caps_unref(c);
    g_object_set(sink, "sync", FALSE, "max-buffers", 0, "wait-on-eos", FALSE, NULL);
    gst_bin_add_many(GST_BIN(pipeline), src, dec, sink, NULL);
    CHECK(gst_element_link_many(src, dec, sink, NULL), "link");
    CHECK(gst_element_set_state(pipeline, GST_STATE_PLAYING) != GST_STATE_CHANGE_FAILURE, "playing");
    g_free(caps);
    frame_index = 0;
}

static void teardown(void)
{
    gst_element_set_state(pipeline, GST_STATE_NULL);
    gst_object_unref(pipeline);
}

static void push(int n, guint64 first_pts_index)
{
    for (int i = 0; i < n; i++) {
        GstBuffer *b = gst_buffer_new_allocate(NULL, 64, NULL);
        gst_buffer_memset(b, 0, 0x42, 64);
        GST_BUFFER_PTS(b) = (first_pts_index + i) * GST_SECOND / 30;
        GST_BUFFER_DURATION(b) = GST_SECOND / 30;
        CHECK(gst_app_src_push_buffer(GST_APP_SRC(src), b) == GST_FLOW_OK, "push");
    }
}

/* Pull one decoded frame and verify its content encodes the expected decoder frame number. */
static void expect_frame(guint64 pts_index, guint64 system_frame, int width, int height)
{
    GstSample *s = gst_app_sink_try_pull_sample(GST_APP_SINK(sink), 3 * GST_SECOND);
    CHECK(s, "no frame for pts index %" G_GUINT64_FORMAT, pts_index);
    GstVideoInfo info;
    CHECK(gst_video_info_from_caps(&info, gst_sample_get_caps(s)), "caps");
    CHECK(GST_VIDEO_INFO_FORMAT(&info) == GST_VIDEO_FORMAT_NV12, "format %s",
            gst_video_format_to_string(GST_VIDEO_INFO_FORMAT(&info)));
    CHECK(GST_VIDEO_INFO_WIDTH(&info) == width && GST_VIDEO_INFO_HEIGHT(&info) == height,
            "size %dx%d", GST_VIDEO_INFO_WIDTH(&info), GST_VIDEO_INFO_HEIGHT(&info));
    GstBuffer *b = gst_sample_get_buffer(s);
    CHECK(GST_BUFFER_PTS(b) == pts_index * GST_SECOND / 30, "pts %" GST_TIME_FORMAT " for index %" G_GUINT64_FORMAT,
            GST_TIME_ARGS(GST_BUFFER_PTS(b)), pts_index);
    GstVideoFrame f;
    CHECK(gst_video_frame_map(&f, &info, b, GST_MAP_READ), "map");
    const guint8 *y = GST_VIDEO_FRAME_PLANE_DATA(&f, 0), *uv = GST_VIDEO_FRAME_PLANE_DATA(&f, 1);
    const int ys = GST_VIDEO_FRAME_PLANE_STRIDE(&f, 0), uvs = GST_VIDEO_FRAME_PLANE_STRIDE(&f, 1);
    for (int row = 0; row < height; row += height / 7 + 1)
        for (int x = 0; x < width; x += 37) {
            const guint8 want = (guint8)(system_frame * 7 + x);
            CHECK(y[row * ys + x] == want, "Y(%d,%d)=%#x want %#x (frame %" G_GUINT64_FORMAT ")",
                    x, row, y[row * ys + x], want, system_frame);
        }
    CHECK(y[(height - 1) * ys + width - 1] == (guint8)(system_frame * 7 + width - 1), "last Y pixel (crop)");
    for (int row = 0; row < height / 2; row += 17)
        for (int x = 0; x < width / 2; x += 13) {
            CHECK(uv[row * uvs + 2 * x] == (guint8)(system_frame * 3), "U(%d,%d)", x, row);
            CHECK(uv[row * uvs + 2 * x + 1] == (guint8)(system_frame * 5), "V(%d,%d)", x, row);
        }
    gst_video_frame_unmap(&f);
    gst_sample_unref(s);
}

static void expect_no_frame(void)
{
    GstSample *s = gst_app_sink_try_pull_sample(GST_APP_SINK(sink), GST_SECOND / 5);
    CHECK(!s, "unexpected frame");
}

int main(int argc, char **argv)
{
    gst_init(&argc, &argv);
    const char *layout = g_getenv("FAKE_AMC_LAYOUT");

    /* Registration: H.264 is a hardware decoder (c2.qti), HEVC a Google software one. */
    GstElementFactory *h264 = gst_element_factory_find("vnnamcdec_h264");
    GstElementFactory *h265 = gst_element_factory_find("vnnamcdec_h265");
    CHECK(h264, "h264 not registered");
    CHECK(!h265, "software HEVC decoder must not be registered");
    CHECK(gst_plugin_feature_get_rank(GST_PLUGIN_FEATURE(h264)) > GST_RANK_PRIMARY, "rank above gst-libav");
    gst_object_unref(h264);

    /* Steady state + latency: 3 frames in, at most 1 out until more input arrives. */
    build(1280, 720);
    push(12, 0);
    for (guint64 i = 0; i < 9; i++) expect_frame(i, i, 1280, 720);

    /* Drain the way wg_transform does (Wine MFT/DMO path): EOS, then stream-start and a
     * new segment so decoding continues. Every pending frame must come out at EOS. */
    GstPad *pad = gst_element_get_static_pad(dec, "sink");
    GstSegment segment;
    gst_segment_init(&segment, GST_FORMAT_TIME);
    CHECK(gst_pad_send_event(pad, gst_event_new_eos()), "eos event");
    for (guint64 i = 9; i < 12; i++) expect_frame(i, i, 1280, 720);
    expect_no_frame();
    CHECK(gst_pad_send_event(pad, gst_event_new_stream_start("again")), "stream-start");
    CHECK(gst_pad_send_event(pad, gst_event_new_segment(&segment)), "segment");

    /* Decoding continues after the drain (the codec was flushed and reused). */
    for (guint64 i = 12; i < 17; i++) {
        GstBuffer *b = gst_buffer_new_allocate(NULL, 64, NULL);
        GST_BUFFER_PTS(b) = i * GST_SECOND / 30;
        CHECK(gst_pad_chain(pad, b) == GST_FLOW_OK, "chain after drain");
    }
    for (guint64 i = 12; i < 14; i++) expect_frame(i, i, 1280, 720);

    /* Flush (seek): frames still inside the codec are discarded, new ones decode. */
    CHECK(gst_pad_send_event(pad, gst_event_new_flush_start()), "flush-start");
    CHECK(gst_pad_send_event(pad, gst_event_new_flush_stop(TRUE)), "flush-stop");
    CHECK(gst_pad_send_event(pad, gst_event_new_segment(&segment)), "segment");
    while (gst_app_sink_try_pull_sample(GST_APP_SINK(sink), GST_SECOND / 5)) ; /* pre-flush leftovers */
    for (guint64 i = 100; i < 104; i++) {
        GstBuffer *b = gst_buffer_new_allocate(NULL, 64, NULL);
        GST_BUFFER_PTS(b) = i * GST_SECOND / 30;
        CHECK(gst_pad_chain(pad, b) == GST_FLOW_OK, "chain after flush");
    }
    /* system frame numbers keep counting across a flush: 17..20 */
    expect_frame(100, 17, 1280, 720);

    /* EOS: everything remaining is output. */
    CHECK(gst_pad_send_event(pad, gst_event_new_eos()), "final eos");
    for (guint64 i = 101; i < 104; i++) expect_frame(i, i - 100 + 17, 1280, 720);
    expect_no_frame();
    gst_object_unref(pad);
    teardown();

    /* Odd size: crop and chroma rounding. */
    build(854, 480);
    push(4, 0);
    gst_app_src_end_of_stream(GST_APP_SRC(src));
    for (guint64 i = 0; i < 4; i++) expect_frame(i, i, 854, 480);
    teardown();

    printf("PASS: vnnamc layout=%s (registration, latency, wg_transform-style drain, flush, EOS, crop)\n", layout ? layout : "nv12");
    return 0;
}
