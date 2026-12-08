/*
 * M06 audio: the shared IMA ADPCM vectors (tests/adpcm/vectors.tsv, the lines core's AdpcmVectorsTest
 * checks), then the board's stream on Vosk's demo recording and on silence: the pre-roll goes out
 * first, every block once, sequence numbers count up with no gap, and the blocks decode back to the
 * recording.
 */
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <zephyr/ztest.h>

#include "audio_stream.h"
#include "ima_adpcm.h"

/* ---- Shared vectors ------------------------------------------------------------------------ */

static const char vectors_tsv[] = {
#include "adpcm_vectors.tsv.inc"
	0};

#define MAX_BLOCK 465

struct vector {
	char name[32];
	uint8_t step_in;
	int16_t samples[MAX_BLOCK];
	size_t count;
	uint8_t codes[MAX_BLOCK / 2 + 1];
	size_t codes_len;
	uint8_t step_out;
	int16_t decoded[MAX_BLOCK];
	size_t decoded_count;
};

static struct vector vec;

/* Copies one tab-separated field starting at [p] into [out]; returns the start of the next field. */
static const char *field(const char *p, char *out, size_t cap)
{
	size_t n = 0;

	while (*p && *p != '\t' && *p != '\n') {
		if (n + 1 < cap) {
			out[n++] = *p;
		}
		p++;
	}
	out[n] = 0;
	return *p == '\t' ? p + 1 : p;
}

static size_t parse_ints(const char *text, int16_t *out, size_t cap)
{
	size_t n = 0;
	char *end;

	while (*text && n < cap) {
		out[n++] = (int16_t)strtol(text, &end, 10);
		text = *end == ',' ? end + 1 : end;
	}
	return n;
}

static size_t parse_hex(const char *text, uint8_t *out, size_t cap)
{
	size_t n = 0;

	for (; text[0] && text[1] && n < cap; text += 2) {
		char byte[3] = {text[0], text[1], 0};

		out[n++] = (uint8_t)strtoul(byte, NULL, 16);
	}
	return n;
}

static char text[8192];

/* Reads the vector on the line starting at [line]; returns the next line, or NULL at the end. */
static const char *next_vector(const char *line, bool *got)
{
	*got = false;
	while (*line == '#' || *line == '\n') {
		while (*line && *line != '\n') {
			line++;
		}
		if (*line) {
			line++;
		}
	}
	if (!*line) {
		return NULL;
	}
	const char *p = field(line, vec.name, sizeof(vec.name));

	p = field(p, text, sizeof(text));
	vec.step_in = (uint8_t)atoi(text);
	p = field(p, text, sizeof(text));
	vec.count = parse_ints(text, vec.samples, MAX_BLOCK);
	p = field(p, text, sizeof(text));
	vec.codes_len = parse_hex(text, vec.codes, sizeof(vec.codes));
	p = field(p, text, sizeof(text));
	vec.step_out = (uint8_t)atoi(text);
	p = field(p, text, sizeof(text));
	vec.decoded_count = parse_ints(text, vec.decoded, MAX_BLOCK);
	*got = true;
	return *p == '\n' ? p + 1 : p;
}

ZTEST(adpcm, test_every_shared_vector_encodes_and_decodes_exactly)
{
	int seen = 0;
	bool got;

	for (const char *line = vectors_tsv; line; ) {
		line = next_vector(line, &got);
		if (!got) {
			break;
		}
		seen++;
		uint8_t codes[MAX_BLOCK / 2 + 1];
		int16_t predictor;
		uint8_t step = vec.step_in;
		int n = ima_encode(vec.samples, vec.count, &step, &predictor, codes);

		zassert_equal(n, (int)vec.codes_len, "%s: %d code bytes, want %zu", vec.name, n, vec.codes_len);
		zassert_mem_equal(codes, vec.codes, vec.codes_len, "%s: codes", vec.name);
		zassert_equal(step, vec.step_out, "%s: step %d, want %d", vec.name, step, vec.step_out);
		zassert_equal(predictor, vec.samples[0], "%s: predictor", vec.name);

		int16_t out[MAX_BLOCK];

		zassert_equal(vec.decoded_count, vec.count, "%s", vec.name);
		zassert_ok(ima_decode(vec.samples[0], vec.step_in, vec.codes, vec.count - 1, out));
		zassert_mem_equal(out, vec.decoded, vec.count * sizeof(int16_t), "%s: decoded", vec.name);
	}
	zassert_equal(seen, 12, "the file holds %d vectors", seen);
}

ZTEST(adpcm, test_bad_arguments_are_refused)
{
	int16_t s[2] = {0, 0};
	int16_t p;
	uint8_t codes[1];
	uint8_t step = 89;

	zassert_equal(ima_encode(s, 2, &step, &p, codes), -1, "step index 89");
	step = 0;
	zassert_equal(ima_encode(s, 0, &step, &p, codes), -1, "an empty block");
	zassert_equal(ima_decode(0, 89, codes, 1, s), -1, "step index 89");
}

ZTEST_SUITE(adpcm, NULL, NULL, NULL, NULL, NULL);

/* ---- The board's stream -------------------------------------------------------------------- */

static const uint8_t speech_wav[] = {
#include "speech.wav.inc"
};

#define RATE 16000
/* Zephyr builds with -std=c17, where math.h leaves M_PI out. */
#define TWO_PI 6.283185307179586
#define MAX_SAMPLES (RATE * 12)
#define MAX_BLOCKS (MAX_SAMPLES / STREAM_FRAME_SAMPLES + 1)

static int16_t speech[MAX_SAMPLES];
static size_t speech_len;

/* What the stream sent: each block's sequence, the frame index it was made from, and its samples. */
static struct {
	size_t count;
	uint16_t sequence[MAX_BLOCKS];
	int16_t samples[MAX_BLOCKS][STREAM_FRAME_SAMPLES];
	uint16_t lengths[MAX_BLOCKS];
	size_t frame[MAX_BLOCKS];
} sent;

/* The input frame the next block sent was made from (set by feed(), from the ring's fill). */
static size_t next_frame;

static void collect(const struct ouver_audio *block, void *ctx)
{
	ARG_UNUSED(ctx);
	zassert_true(sent.count < MAX_BLOCKS);
	zassert_equal(block->codes_len, (block->sample_count + 1) / 2);
	sent.sequence[sent.count] = block->sequence;
	sent.lengths[sent.count] = block->sample_count + 1;
	sent.frame[sent.count] = next_frame++;
	zassert_ok(ima_decode(block->predictor, block->step_index, block->codes, block->sample_count,
			      sent.samples[sent.count]));
	sent.count++;
}

static uint32_t le32(const uint8_t *p)
{
	return p[0] | (p[1] << 8) | (p[2] << 16) | ((uint32_t)p[3] << 24);
}

static void *stream_setup(void)
{
	size_t at = 12;

	while (at + 8 <= sizeof(speech_wav)) {
		uint32_t size = le32(speech_wav + at + 4);
		const uint8_t *body = speech_wav + at + 8;

		if (memcmp(speech_wav + at, "data", 4) == 0) {
			speech_len = MIN(size / 2, MAX_SAMPLES);
			for (size_t i = 0; i < speech_len; i++) {
				speech[i] = (int16_t)(body[2 * i] | (body[2 * i + 1] << 8));
			}
		}
		at += 8 + size + (size & 1);
	}
	zassert_true(speech_len > RATE * 5);
	return NULL;
}

static void stream_before(void *f)
{
	ARG_UNUSED(f);
	memset(&sent, 0, sizeof(sent));
}

static struct audio_stream stream;

/* Feeds [n] samples in 20 ms frames; returns the number of starts and ends heard. */
static void feed(const int16_t *s, size_t n, int *starts, int *ends, size_t *first_start_frame)
{
	*starts = 0;
	*ends = 0;
	*first_start_frame = SIZE_MAX;
	for (size_t at = 0; at + STREAM_FRAME_SAMPLES <= n; at += STREAM_FRAME_SAMPLES) {
		size_t f = at / STREAM_FRAME_SAMPLES;
		/* Blocks sent now are the ring's frames, oldest first, ending with this one. */
		next_frame = f + 1 - MIN(stream.count + 1, STREAM_PREROLL_FRAMES);
		enum loudness_event e = audio_stream_feed(&stream, s + at, STREAM_FRAME_SAMPLES, collect, NULL);

		if (e == LOUDNESS_STARTED) {
			if (*starts == 0) {
				*first_start_frame = at / STREAM_FRAME_SAMPLES;
			}
			(*starts)++;
		} else if (e == LOUDNESS_ENDED) {
			(*ends)++;
		}
	}
}

ZTEST(stream, test_silence_sends_nothing)
{
	static int16_t quiet[RATE * 3];
	int starts, ends;
	size_t first;

	audio_stream_init(&stream);
	feed(quiet, ARRAY_SIZE(quiet), &starts, &ends, &first);
	zassert_equal(starts, 0);
	zassert_equal(sent.count, 0, "no audio leaves the board in silence");
}

ZTEST(stream, test_speech_goes_out_with_its_pre_roll_and_decodes_back)
{
	/* Two seconds of quiet first, so the full pre-roll is in the ring when speech starts. */
	static int16_t input[RATE * 2 + MAX_SAMPLES];
	size_t lead = RATE * 2;
	size_t n = lead + speech_len;
	int starts, ends;
	size_t first;

	memset(input, 0, lead * sizeof(int16_t));
	memcpy(input + lead, speech, speech_len * sizeof(int16_t));
	audio_stream_init(&stream);
	feed(input, n, &starts, &ends, &first);

	zassert_true(starts >= 1, "speech heard");
	zassert_true(sent.count > STREAM_PREROLL_FRAMES, "%zu blocks", sent.count);
	for (size_t i = 0; i < sent.count; i++) {
		zassert_equal(sent.sequence[i], (uint16_t)i, "block %zu has sequence %u", i, sent.sequence[i]);
		zassert_equal(sent.lengths[i], STREAM_FRAME_SAMPLES);
	}

	/*
	 * The first block sent is the frame STREAM_PREROLL_FRAMES - 1 before the one that reported the
	 * start; frames only move forward (none sent twice); every block decodes back to its input frame
	 * closely: signal to noise over 15 dB on all the audio sent, and the predictor exact.
	 */
	size_t frame0 = first + 1 - STREAM_PREROLL_FRAMES;
	double signal = 0, noise = 0;

	zassert_equal(sent.frame[0], frame0, "first block from frame %zu, want %zu", sent.frame[0], frame0);
	for (size_t i = 0; i < sent.count; i++) {
		const int16_t *want = input + sent.frame[i] * STREAM_FRAME_SAMPLES;

		zassert_true(i == 0 || sent.frame[i] > sent.frame[i - 1], "block %zu goes back", i);
		zassert_equal(sent.samples[i][0], want[0], "block %zu predictor", i);
		for (size_t k = 0; k < STREAM_FRAME_SAMPLES; k++) {
			double d = (double)want[k] - sent.samples[i][k];

			signal += (double)want[k] * want[k];
			noise += d * d;
		}
	}
	double snr = 10 * log10(signal / noise);

	zassert_true(snr > 15.0, "SNR %.1f dB", snr);
	/* The pre-roll starts before the first loud frame, so the onset of speech is not cut. */
	size_t loud = 0;

	while (loud * STREAM_FRAME_SAMPLES < n) {
		const int16_t *fr = input + loud * STREAM_FRAME_SAMPLES;
		int peak = 0;

		for (size_t k = 0; k < STREAM_FRAME_SAMPLES; k++) {
			peak = MAX(peak, abs(fr[k]));
		}
		if (peak > 2000) {
			break;
		}
		loud++;
	}
	zassert_true(frame0 < loud, "pre-roll starts at frame %zu, first loud frame %zu", frame0, loud);
	/* Between bursts, frames are skipped: not all of the recording is sent. */
	zassert_true(sent.count < n / STREAM_FRAME_SAMPLES, "%zu of %zu frames", sent.count, n / STREAM_FRAME_SAMPLES);
	zassert_equal(starts, ends + (stream.speaking ? 1 : 0), "starts %d ends %d", starts, ends);
}

ZTEST(stream, test_no_frame_is_sent_twice_across_bursts)
{
	/* Speech, a long pause, speech again: the second pre-roll holds only frames not sent yet. */
	static int16_t input[MAX_SAMPLES];
	size_t part = RATE * 3;
	int starts, ends;
	size_t first;

	memset(input, 0, sizeof(input));
	/* A loud 1 kHz tone burst at 1 s and at 6 s, each 0.5 s long. */
	for (size_t i = 0; i < RATE / 2; i++) {
		int16_t v = (int16_t)(8000 * sin(TWO_PI * 1000 * i / RATE));

		input[RATE + i] = v;
		input[RATE * 6 + i] = v;
	}
	audio_stream_init(&stream);
	/* Low noise under everything, so the detector has a background. */
	for (size_t i = 0; i < part * 3; i++) {
		input[i] += (int16_t)((i * 7919) % 61) - 30;
	}
	feed(input, part * 3, &starts, &ends, &first);
	zassert_equal(starts, 2, "two bursts, %d", starts);
	zassert_equal(ends, 2, "both ended, %d", ends);
	/* Sequences are consecutive, and the block count never passes the frames fed. */
	for (size_t i = 0; i < sent.count; i++) {
		zassert_equal(sent.sequence[i], (uint16_t)i);
	}
	zassert_true(sent.count <= part * 3 / STREAM_FRAME_SAMPLES);
	/* Each burst: up to 30 frames of pre-roll, 25 of tone, 20 of hangover. */
	zassert_true(sent.count <= 2 * (STREAM_PREROLL_FRAMES + 25 + 20 + 1), "%zu blocks", sent.count);
}

ZTEST(stream, test_the_sequence_wraps_at_16_bits)
{
	static int16_t tone[RATE];
	int starts, ends;
	size_t first;

	for (size_t i = 0; i < ARRAY_SIZE(tone); i++) {
		tone[i] = (i >= RATE / 4) ? (int16_t)(8000 * sin(TWO_PI * 500 * i / RATE)) : (int16_t)((i % 7) - 3);
	}
	audio_stream_init(&stream);
	stream.sequence = 0xFFFE;
	feed(tone, ARRAY_SIZE(tone), &starts, &ends, &first);
	zassert_true(sent.count > 3);
	zassert_equal(sent.sequence[0], 0xFFFE);
	zassert_equal(sent.sequence[1], 0xFFFF);
	zassert_equal(sent.sequence[2], 0);
}

ZTEST_SUITE(stream, NULL, stream_setup, stream_before, NULL, NULL);
