/*
 * Speech-louder-than-background detector on a real recording (Vosk's demo, a man reading) and on
 * planted steady noises that must never trigger: white noise quiet and loud, a low fan-like rumble,
 * mains hum, a DC offset. Speech over a steady noise must still trigger, after the noise alone did not.
 */
#include <math.h>
#include <string.h>
#include <zephyr/ztest.h>

#include "loudness.h"

static const uint8_t speech_wav[] = {
#include "speech.wav.inc"
};

#define RATE 16000
#define MAX_SAMPLES (RATE * 12)

static int16_t speech[MAX_SAMPLES];
static size_t speech_len;
static int16_t buf[MAX_SAMPLES];

static uint32_t le32(const uint8_t *p)
{
	return p[0] | (p[1] << 8) | (p[2] << 16) | ((uint32_t)p[3] << 24);
}

static void *setup(void)
{
	/* RIFF/WAVE: check the format, then copy the data chunk. */
	zassert_mem_equal(speech_wav, "RIFF", 4);
	size_t at = 12;

	while (at + 8 <= sizeof(speech_wav)) {
		uint32_t size = le32(speech_wav + at + 4);
		const uint8_t *body = speech_wav + at + 8;

		if (memcmp(speech_wav + at, "fmt ", 4) == 0) {
			zassert_equal(body[0] | (body[1] << 8), 1, "PCM");
			zassert_equal(body[2] | (body[3] << 8), 1, "mono");
			zassert_equal(le32(body + 4), RATE, "16 kHz");
			zassert_equal(body[14] | (body[15] << 8), 16, "16-bit");
		} else if (memcmp(speech_wav + at, "data", 4) == 0) {
			speech_len = MIN(size / 2, MAX_SAMPLES);
			for (size_t i = 0; i < speech_len; i++) {
				speech[i] = (int16_t)(body[2 * i] | (body[2 * i + 1] << 8));
			}
		}
		at += 8 + size + (size & 1);
	}
	zassert_true(speech_len > RATE * 5, "the recording is %zu samples", speech_len);
	return NULL;
}

struct run {
	int starts;
	int ends;
	size_t first_start; /* sample index of the frame that reported it */
	bool speech_at_end;
};

static struct run detect(const int16_t *s, size_t n)
{
	struct loudness d;
	struct run r = {.first_start = SIZE_MAX};

	loudness_init(&d);
	for (size_t at = 0; at + LOUDNESS_FRAME_SAMPLES <= n; at += LOUDNESS_FRAME_SAMPLES) {
		enum loudness_event e = loudness_feed(&d, s + at, LOUDNESS_FRAME_SAMPLES);

		if (e == LOUDNESS_STARTED) {
			r.starts++;
			r.first_start = MIN(r.first_start, at);
		} else if (e == LOUDNESS_ENDED) {
			r.ends++;
		}
	}
	r.speech_at_end = d.speech;
	return r;
}

static int16_t clip(float v)
{
	return (int16_t)(v > 32767.0f ? 32767.0f : v < -32768.0f ? -32768.0f : v);
}

static uint32_t seed;

/* Uniform white noise in [-1, 1), seeded so every run is the same. */
static float white(void)
{
	seed = seed * 1664525u + 1013904223u;
	return (float)(int32_t)seed / 2147483648.0f;
}

static float rms(const int16_t *s, size_t n)
{
	double sum = 0.0;

	for (size_t i = 0; i < n; i++) {
		sum += (double)s[i] * s[i];
	}
	return (float)sqrt(sum / (double)n);
}

ZTEST(loudness, test_the_recorded_speech_is_detected_and_ends_after_it)
{
	/* The recording followed by one second of silence. */
	memcpy(buf, speech, speech_len * sizeof(int16_t));
	memset(buf + speech_len, 0, RATE * sizeof(int16_t));
	struct run r = detect(buf, speech_len + RATE);

	zassert_true(r.starts >= 1, "speech never detected");
	zassert_true(r.starts <= 12, "%d starts: flickering", r.starts);
	zassert_true(r.first_start < 2 * RATE, "first start at %zu ms", r.first_start * 1000 / RATE);
	zassert_false(r.speech_at_end, "speech still on after a second of silence");
	zassert_equal(r.starts, r.ends);
}

ZTEST(loudness, test_steady_white_noise_never_triggers_quiet_or_loud)
{
	static const float levels[] = {300.0f, 3000.0f, 12000.0f};

	for (size_t k = 0; k < ARRAY_SIZE(levels); k++) {
		seed = 1 + k;
		for (size_t i = 0; i < 8 * RATE; i++) {
			buf[i] = clip(levels[k] * white());
		}
		struct run r = detect(buf, 8 * RATE);

		zassert_equal(r.starts, 0, "white noise at %d triggered", (int)levels[k]);
	}
}

ZTEST(loudness, test_a_fan_like_rumble_and_mains_hum_never_trigger)
{
	float low = 0.0f;

	seed = 7;
	for (size_t i = 0; i < 8 * RATE; i++) {
		/* One-pole low-pass at about 150 Hz: the rumble of a fan or a car. */
		low += 0.06f * (white() - low);
		buf[i] = clip(20000.0f * low);
	}
	zassert_equal(detect(buf, 8 * RATE).starts, 0, "rumble triggered");

	for (size_t i = 0; i < 8 * RATE; i++) {
		float t = (float)i / RATE;

		buf[i] = clip(6000.0f * sinf(2.0f * 3.14159265f * 100.0f * t) + 1500.0f * sinf(2.0f * 3.14159265f * 300.0f * t));
	}
	zassert_equal(detect(buf, 8 * RATE).starts, 0, "hum triggered");
}

ZTEST(loudness, test_silence_and_a_dc_offset_never_trigger)
{
	memset(buf, 0, 4 * RATE * sizeof(int16_t));
	zassert_equal(detect(buf, 4 * RATE).starts, 0);
	for (size_t i = 0; i < 4 * RATE; i++) {
		buf[i] = (i < 2 * RATE) ? 0 : 3000; /* a microphone settling to a DC offset */
	}
	zassert_equal(detect(buf, 4 * RATE).starts, 0);
}

ZTEST(loudness, test_speech_over_a_steady_noise_triggers_only_once_speech_begins)
{
	/* Two seconds of noise alone, then the recording over the same noise, 12 dB below the speech. */
	float noise_level = rms(speech, speech_len) / 4.0f * 1.73f; /* uniform noise: rms = level / sqrt(3) */
	size_t lead = 2 * RATE;
	size_t n = MIN(lead + speech_len, (size_t)MAX_SAMPLES);

	seed = 99;
	for (size_t i = 0; i < n; i++) {
		float v = noise_level * white();

		if (i >= lead) {
			v += speech[i - lead];
		}
		buf[i] = clip(v);
	}
	struct run r = detect(buf, n);

	zassert_true(r.starts >= 1, "speech over noise not detected");
	zassert_true(r.first_start >= lead, "triggered by the noise alone at %zu ms", r.first_start * 1000 / RATE);
}

ZTEST(loudness, test_speech_with_a_dc_offset_is_still_detected)
{
	size_t n = MIN(speech_len, (size_t)MAX_SAMPLES);

	for (size_t i = 0; i < n; i++) {
		buf[i] = clip((float)speech[i] + 3000.0f);
	}
	zassert_true(detect(buf, n).starts >= 1);
}

ZTEST(loudness, test_level_of_an_empty_frame_is_zero)
{
	zassert_equal(loudness_level_db(buf, 0), 0.0f);
}

ZTEST_SUITE(loudness, NULL, setup, NULL, NULL, NULL);
