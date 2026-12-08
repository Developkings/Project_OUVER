/*
 * PDM microphone, speech detector and audio stream. The microphone's supply is switched on only while
 * MODE asks for detection or streaming; otherwise the thread sleeps on a semaphore and the PDM
 * peripheral is stopped. dmic_read() blocks on the kernel until a 20 ms block is ready, so nothing polls.
 */
#include <zephyr/audio/dmic.h>
#include <zephyr/device.h>
#include <zephyr/drivers/regulator.h>
#include <zephyr/kernel.h>

#include "audio_stream.h"
#include "controller.h"
#include "hw.h"

#define SAMPLE_RATE 16000
#define BLOCK_BYTES (LOUDNESS_FRAME_SAMPLES * sizeof(int16_t))
#define BLOCK_COUNT 4
#define READ_TIMEOUT_MS 200

static const struct device *const pdm = DEVICE_DT_GET(DT_NODELABEL(pdm0));
static const struct device *const supply = DEVICE_DT_GET(DT_PATH(msm261d3526hicpm_c_en));

K_MEM_SLAB_DEFINE_STATIC(blocks, BLOCK_BYTES, BLOCK_COUNT, 4);
static K_SEM_DEFINE(wake, 0, 1);
static atomic_t wanted;

static int start(void)
{
	static struct pcm_stream_cfg stream = {
		.pcm_rate = SAMPLE_RATE,
		.pcm_width = 16,
		.block_size = BLOCK_BYTES,
		.mem_slab = &blocks,
	};
	struct dmic_cfg cfg = {
		.io = {
			.min_pdm_clk_freq = 1000000,
			.max_pdm_clk_freq = 3500000,
			.min_pdm_clk_dc = 40,
			.max_pdm_clk_dc = 60,
		},
		.streams = &stream,
		.channel = {
			.req_num_streams = 1,
			.req_num_chan = 1,
			.req_chan_map_lo = dmic_build_channel_map(0, 0, PDM_CHAN_LEFT),
		},
	};
	int err = regulator_enable(supply);

	if (err) {
		return err;
	}
	err = dmic_configure(pdm, &cfg);
	if (!err) {
		err = dmic_trigger(pdm, DMIC_TRIGGER_START);
	}
	if (err) {
		regulator_disable(supply);
	}
	return err;
}

static void stop(void)
{
	dmic_trigger(pdm, DMIC_TRIGGER_STOP);
	regulator_disable(supply);
}

static void send_block(const struct ouver_audio *block, void *ctx)
{
	ARG_UNUSED(ctx);
	ctrl_audio(block);
}

/* About 5 KB with its pre-roll ring: kept out of the thread's stack. */
static struct audio_stream stream;

static void listen(void)
{
	bool speaking = false;

	audio_stream_init(&stream);
	while (atomic_get(&wanted)) {
		void *block;
		size_t size;

		if (dmic_read(pdm, 0, &block, &size, READ_TIMEOUT_MS) != 0) {
			continue;
		}
		/* The controller sends the blocks only in stream mode, and SPEECH only in detect mode. */
		enum loudness_event ev =
			audio_stream_feed(&stream, block, size / sizeof(int16_t), send_block, NULL);

		k_mem_slab_free(&blocks, block);
		if (ev != LOUDNESS_NONE) {
			speaking = ev == LOUDNESS_STARTED;
			ctrl_speech(speaking);
		}
	}
	/* Detection stopped mid-speech: the phone still gets the end, as MODE may change back. */
	if (speaking) {
		ctrl_speech(false);
	}
}

static void mic_thread(void *a, void *b, void *c)
{
	ARG_UNUSED(a);
	ARG_UNUSED(b);
	ARG_UNUSED(c);
	for (;;) {
		k_sem_take(&wake, K_FOREVER);
		if (atomic_get(&wanted) && start() == 0) {
			listen();
			stop();
		}
	}
}

K_THREAD_DEFINE(mic_tid, 2048, mic_thread, NULL, NULL, NULL, 7, 0, 0);

int mic_init(void)
{
	return device_is_ready(pdm) && device_is_ready(supply) ? 0 : -ENODEV;
}

void mic_set_power(bool on)
{
	if (atomic_set(&wanted, on) != on && on) {
		k_sem_give(&wake);
	}
}
