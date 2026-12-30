/*
 * A model of the phone's ALSA plugin (assets/alsa.tzst) for the lab: the same limits (read from its code), a buffer
 * that empties at the sample rate, ALSA_BUFFER_SIZE as the exact buffer size. It plays nothing.
 *   gcc -shared -fPIC -DPIC -O2 alsa-phone-model.c -o libasound_module_pcm_phone.so -lasound
 *   asound.conf:  pcm_type.phone { lib "/path/libasound_module_pcm_phone.so" }  pcm.!default { type phone }
 * PHONE_LOG=1 prints the frames consumed when a stream is closed.
 */
#include <alsa/asoundlib.h>
#include <alsa/pcm_external.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/eventfd.h>
#include <time.h>
#include <unistd.h>

struct phone { snd_pcm_ioplug_t io; double since; snd_pcm_uframes_t base; int running; };

static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec / 1e9; }

static int start(snd_pcm_ioplug_t *io) { struct phone *p = io->private_data; p->since = now(); p->running = 1; return 0; }
static int stop(snd_pcm_ioplug_t *io) { ((struct phone *)io->private_data)->running = 0; return 0; }
static int prepare(snd_pcm_ioplug_t *io) { ((struct phone *)io->private_data)->base = 0; return 0; }

static snd_pcm_sframes_t pointer(snd_pcm_ioplug_t *io) {
    struct phone *p = io->private_data;
    if (!p->running) return p->base % io->buffer_size;
    return (snd_pcm_uframes_t)((now() - p->since) * io->rate) % io->buffer_size;
}

static int phone_close(snd_pcm_ioplug_t *io) { free(io->private_data); return 0; }

static const snd_pcm_ioplug_callback_t callbacks = {
    .start = start, .stop = stop, .prepare = prepare, .pointer = pointer, .close = phone_close,
};

SND_PCM_PLUGIN_DEFINE_FUNC(phone) {
    static const unsigned int access[] = {SND_PCM_ACCESS_RW_INTERLEAVED, SND_PCM_ACCESS_MMAP_INTERLEAVED};
    static const unsigned int formats[] = {SND_PCM_FORMAT_U8, SND_PCM_FORMAT_S16_LE, SND_PCM_FORMAT_S24_3LE,
                                           SND_PCM_FORMAT_S32_LE, SND_PCM_FORMAT_FLOAT_LE};
    struct phone *p = calloc(1, sizeof(*p));
    int err, fixed = getenv("ALSA_BUFFER_SIZE") ? atoi(getenv("ALSA_BUFFER_SIZE")) : 0;
    p->io.version = SND_PCM_IOPLUG_VERSION;
    p->io.name = "phone model";
    p->io.callback = &callbacks;
    p->io.private_data = p;
    p->io.poll_fd = eventfd(1, 0);
    p->io.poll_events = stream == SND_PCM_STREAM_PLAYBACK ? POLLOUT : POLLIN;
    if ((err = snd_pcm_ioplug_create(&p->io, name, stream, mode)) < 0) return err;
    snd_pcm_ioplug_set_param_list(&p->io, SND_PCM_IOPLUG_HW_ACCESS, 2, access);
    snd_pcm_ioplug_set_param_list(&p->io, SND_PCM_IOPLUG_HW_FORMAT, 5, formats);
    snd_pcm_ioplug_set_param_minmax(&p->io, SND_PCM_IOPLUG_HW_CHANNELS, 1, 2);
    snd_pcm_ioplug_set_param_minmax(&p->io, SND_PCM_IOPLUG_HW_RATE, 8000, 48000);
    snd_pcm_ioplug_set_param_minmax(&p->io, SND_PCM_IOPLUG_HW_PERIOD_BYTES, 64, 65536);
    snd_pcm_ioplug_set_param_minmax(&p->io, SND_PCM_IOPLUG_HW_PERIODS, 2, 64);
    if (fixed) snd_pcm_ioplug_set_param_minmax(&p->io, SND_PCM_IOPLUG_HW_BUFFER_BYTES, fixed, fixed);
    *pcmp = p->io.pcm;
    return 0;
}

SND_PCM_PLUGIN_SYMBOL(phone);
