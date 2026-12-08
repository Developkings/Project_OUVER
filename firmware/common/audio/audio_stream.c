/* The board's audio stream: see audio_stream.h. */
#include "audio_stream.h"

#include <string.h>

#include "ima_adpcm.h"

void audio_stream_init(struct audio_stream *s)
{
	memset(s, 0, sizeof(*s));
	loudness_init(&s->detector);
}

/* Sends every block in the ring, oldest first, and empties it. */
static void flush(struct audio_stream *s, stream_emit emit, void *ctx)
{
	for (size_t i = 0; i < s->count; i++) {
		const struct stream_block *b = &s->ring[(s->oldest + i) % STREAM_PREROLL_FRAMES];
		struct ouver_audio block = {
			.sequence = s->sequence++,
			.predictor = b->predictor,
			.step_index = b->step_index,
			.sample_count = b->sample_count,
			.codes = b->codes,
			.codes_len = (uint16_t)((b->sample_count + 1) / 2),
		};

		emit(&block, ctx);
	}
	s->oldest = 0;
	s->count = 0;
}

enum loudness_event audio_stream_feed(struct audio_stream *s, const int16_t *samples, size_t count,
				      stream_emit emit, void *ctx)
{
	if (count == 0) {
		return LOUDNESS_NONE;
	}
	if (count > STREAM_FRAME_SAMPLES) {
		count = STREAM_FRAME_SAMPLES;
	}
	/* The newest frame takes the oldest slot when the ring is full. */
	size_t slot = (s->oldest + s->count) % STREAM_PREROLL_FRAMES;

	if (s->count == STREAM_PREROLL_FRAMES) {
		s->oldest = (s->oldest + 1) % STREAM_PREROLL_FRAMES;
	} else {
		s->count++;
	}
	struct stream_block *b = &s->ring[slot];

	b->step_index = s->step_index;
	b->sample_count = (uint16_t)(count - 1);
	(void)ima_encode(samples, count, &s->step_index, &b->predictor, b->codes);

	enum loudness_event ev = loudness_feed(&s->detector, samples, count);

	if (ev == LOUDNESS_STARTED) {
		s->speaking = true;
	}
	if (s->speaking) {
		/* At the start this sends the whole pre-roll; after it, just this frame. */
		flush(s, emit, ctx);
	}
	if (ev == LOUDNESS_ENDED) {
		s->speaking = false;
	}
	return ev;
}
