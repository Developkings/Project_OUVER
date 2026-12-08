/*
 * Speech-louder-than-background detector (docs/protocol.md 6.1, SPEECH events).
 *
 * Each frame's level (dB of its mean square, DC removed) is compared with a background level that
 * follows quiet frames at once and climbs slowly during loud ones. Speech starts when the level
 * stays ONSET_DB above the background for ONSET_FRAMES frames, and ends after HANGOVER_FRAMES
 * frames below RELEASE_DB. A steady noise, however loud, becomes the background and never
 * triggers, because its frames do not rise above themselves. Plain C, no kernel calls.
 */
#ifndef OUVER_LOUDNESS_H_
#define OUVER_LOUDNESS_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define LOUDNESS_FRAME_SAMPLES 320 /* 20 ms at 16 kHz */
#define LOUDNESS_ONSET_DB 9.0f
#define LOUDNESS_RELEASE_DB 5.0f
#define LOUDNESS_ONSET_FRAMES 3     /* 60 ms */
#define LOUDNESS_HANGOVER_FRAMES 20 /* 400 ms */
#define LOUDNESS_RISE_DB_PER_FRAME 0.06f /* 3 dB per second */
#define LOUDNESS_MIN_SPEECH_DB 40.0f /* below this, nothing counts as speech (about -50 dBFS) */

enum loudness_event { LOUDNESS_NONE = 0, LOUDNESS_STARTED = 1, LOUDNESS_ENDED = -1 };

struct loudness {
	bool primed;
	bool speech;
	float background_db;
	int above;
	int below;
};

void loudness_init(struct loudness *d);

/* The level in dB of one frame of 16-bit samples; 0 for an empty frame. */
float loudness_level_db(const int16_t *samples, size_t count);

/* Feeds one frame (any length; LOUDNESS_FRAME_SAMPLES is what the timings assume). */
enum loudness_event loudness_feed(struct loudness *d, const int16_t *samples, size_t count);

#endif /* OUVER_LOUDNESS_H_ */
