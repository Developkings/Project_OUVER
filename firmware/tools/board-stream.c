/*
 * Makes the recorded board stream the app's instrumented test plays (M06): runs a 16 kHz mono
 * 16-bit WAV through the board's own stream code (audio_stream.c, ima_adpcm.c, loudness.c) and
 * writes every AUDIO packet the board would notify, as it would notify it at an MTU of 247.
 *
 * Output: one record per packet, [frame u32 LE][length u16 LE][packet bytes]. frame is the 20 ms
 * input frame at which the board sent the packet, so a player can keep the board's timing.
 * The WAV gets one second of silence before it and two after it, so the pre-roll is full when
 * speech starts and the detector hears the end.
 *
 * Build and run in WSL (host gcc, no Zephyr needed), from the repository root:
 *   gcc -O2 -Ifirmware/common/audio -Ifirmware/common/protocol firmware/tools/board-stream.c \
 *     firmware/common/audio/{audio_stream,ima_adpcm,loudness}.c firmware/common/protocol/ouver_protocol.c \
 *     -lm -o /tmp/board-stream
 *   /tmp/board-stream tests/fixtures/audio/10001-90210-01803.wav tests/fixtures/audio/board-stream-10001.bin
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "audio_stream.h"
#include "ouver_protocol.h"

#define RATE 16000
#define PACKET_SIZE 244 /* ATT MTU 247 */
#define LEAD_SAMPLES RATE
#define TAIL_SAMPLES (RATE * 2)

static FILE *out;
static unsigned long frame_now;
static unsigned long packets;

static void write_le(unsigned long v, int bytes)
{
	for (int i = 0; i < bytes; i++) {
		fputc((int)((v >> (8 * i)) & 0xFF), out);
	}
}

/* The same encoding as ctrl_audio() in display/src/controller.c. */
static void emit(const struct ouver_audio *block, void *ctx)
{
	(void)ctx;
	struct ouver_msg msg = {.type = OUVER_AUDIO, .audio = *block};
	uint8_t payload[OUVER_AUDIO_HEADER + STREAM_CODE_BYTES];
	uint8_t packet[OUVER_HEADER_SIZE + sizeof(payload)];
	int len = ouver_encode(&msg, payload, sizeof(payload));
	int n = len < 0 ? -1 : ouver_fragment(OUVER_AUDIO, 0, payload, (size_t)len, PACKET_SIZE, 0, packet);

	if (n <= 0) {
		fprintf(stderr, "block %u does not encode\n", block->sequence);
		exit(1);
	}
	write_le(frame_now, 4);
	write_le((unsigned long)n, 2);
	fwrite(packet, 1, (size_t)n, out);
	packets++;
}

static unsigned long le(const uint8_t *p, int bytes)
{
	unsigned long v = 0;

	for (int i = bytes - 1; i >= 0; i--) {
		v = (v << 8) | p[i];
	}
	return v;
}

/* Reads the WAV's data chunk; refuses anything but 16 kHz mono 16-bit PCM. */
static int16_t *read_wav(const char *path, size_t *count)
{
	FILE *f = fopen(path, "rb");

	if (!f) {
		perror(path);
		exit(1);
	}
	fseek(f, 0, SEEK_END);
	long size = ftell(f);
	fseek(f, 0, SEEK_SET);
	uint8_t *bytes = malloc((size_t)size);

	if (!bytes || fread(bytes, 1, (size_t)size, f) != (size_t)size || size < 12 ||
	    memcmp(bytes, "RIFF", 4) != 0 || memcmp(bytes + 8, "WAVE", 4) != 0) {
		fprintf(stderr, "%s: not a WAV file\n", path);
		exit(1);
	}
	fclose(f);

	int format_ok = 0;
	size_t at = 12;

	while (at + 8 <= (size_t)size) {
		unsigned long len = le(bytes + at + 4, 4);
		const uint8_t *body = bytes + at + 8;

		if (at + 8 + len > (size_t)size) {
			break;
		}
		if (memcmp(bytes + at, "fmt ", 4) == 0 && len >= 16) {
			format_ok = le(body, 2) == 1 && le(body + 2, 2) == 1 && le(body + 4, 4) == RATE &&
				    le(body + 14, 2) == 16;
		} else if (memcmp(bytes + at, "data", 4) == 0) {
			if (!format_ok) {
				break;
			}
			*count = len / 2;
			int16_t *samples = malloc(*count * sizeof(int16_t));

			for (size_t i = 0; i < *count; i++) {
				samples[i] = (int16_t)le(body + 2 * i, 2);
			}
			free(bytes);
			return samples;
		}
		at += 8 + len + (len & 1);
	}
	fprintf(stderr, "%s: needs 16 kHz mono 16-bit PCM\n", path);
	exit(1);
}

int main(int argc, char **argv)
{
	if (argc != 3) {
		fprintf(stderr, "usage: board-stream <in.wav> <out.bin>\n");
		return 2;
	}
	size_t count;
	int16_t *speech = read_wav(argv[1], &count);
	size_t total = LEAD_SAMPLES + count + TAIL_SAMPLES;
	int16_t *input = calloc(total, sizeof(int16_t));

	memcpy(input + LEAD_SAMPLES, speech, count * sizeof(int16_t));
	out = fopen(argv[2], "wb");
	if (!out) {
		perror(argv[2]);
		return 1;
	}

	static struct audio_stream stream;
	int starts = 0;

	audio_stream_init(&stream);
	for (size_t at = 0; at + STREAM_FRAME_SAMPLES <= total; at += STREAM_FRAME_SAMPLES) {
		frame_now = at / STREAM_FRAME_SAMPLES;
		if (audio_stream_feed(&stream, input + at, STREAM_FRAME_SAMPLES, emit, NULL) == LOUDNESS_STARTED) {
			starts++;
		}
	}
	fclose(out);
	printf("%lu packets in %d bursts from %zu frames\n", packets, starts, total / STREAM_FRAME_SAMPLES);
	return stream.speaking ? 1 : 0;
}
