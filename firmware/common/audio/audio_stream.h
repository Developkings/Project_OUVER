/*
 * The board's audio stream (M06; docs/protocol.md 6.3): every 20 ms frame of the microphone is
 * encoded as one independent IMA ADPCM block and kept in a pre-roll ring. When the speech detector
 * (loudness.h) hears speech start, the ring's blocks go out first, oldest first, so the phone also
 * gets the start of the first word; then every frame goes out until the detector hears the end
 * (its 400 ms hangover included). Blocks already sent leave the ring, so nothing is sent twice.
 * Each block sent gets the next sequence number; a block the link then cannot send leaves a gap the
 * phone sees as a lost frame. Plain C, no kernel calls, so native_sim tests drive it directly.
 */
#ifndef OUVER_AUDIO_STREAM_H_
#define OUVER_AUDIO_STREAM_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "loudness.h"
#include "ouver_protocol.h"

#define STREAM_FRAME_SAMPLES LOUDNESS_FRAME_SAMPLES /* 20 ms at 16 kHz */
#define STREAM_CODE_BYTES (STREAM_FRAME_SAMPLES / 2)
#define STREAM_PREROLL_FRAMES 30 /* 600 ms before the detector's start */

struct stream_block {
	int16_t predictor;
	uint8_t step_index;
	uint16_t sample_count; /* samples after the predictor */
	uint8_t codes[STREAM_CODE_BYTES];
};

struct audio_stream {
	struct loudness detector;
	struct stream_block ring[STREAM_PREROLL_FRAMES];
	size_t oldest;
	size_t count;
	uint8_t step_index;
	uint16_t sequence;
	bool speaking;
};

/* Called for every block to send, in order; [block] is valid only during the call. */
typedef void (*stream_emit)(const struct ouver_audio *block, void *ctx);

void audio_stream_init(struct audio_stream *s);

/*
 * Feeds one frame of at most STREAM_FRAME_SAMPLES samples (more are ignored). Blocks to send go to
 * [emit]; the return value is the detector's event for this frame (started, ended or none).
 */
enum loudness_event audio_stream_feed(struct audio_stream *s, const int16_t *samples, size_t count,
				      stream_emit emit, void *ctx);

#endif /* OUVER_AUDIO_STREAM_H_ */
