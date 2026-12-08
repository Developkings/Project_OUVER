/* Speech-louder-than-background detector: see loudness.h. */
#include "loudness.h"

#include <math.h>

void loudness_init(struct loudness *d)
{
	d->primed = false;
	d->speech = false;
	d->background_db = 0.0f;
	d->above = 0;
	d->below = 0;
}

float loudness_level_db(const int16_t *s, size_t n)
{
	if (n == 0) {
		return 0.0f;
	}
	int64_t sum = 0;

	for (size_t i = 0; i < n; i++) {
		sum += s[i];
	}
	/* Mean removed, so a microphone's DC offset is not heard as sound. */
	float mean = (float)sum / (float)n;
	/* Float, not double: the Cortex-M4F has no double-precision unit, and dB needs no more. */
	float power = 0.0f;

	for (size_t i = 0; i < n; i++) {
		float v = (float)s[i] - mean;

		power += v * v;
	}
	return 10.0f * log10f(power / (float)n + 1.0f);
}

enum loudness_event loudness_feed(struct loudness *d, const int16_t *s, size_t n)
{
	float level = loudness_level_db(s, n);

	if (!d->primed) {
		d->primed = true;
		d->background_db = level;
		return LOUDNESS_NONE;
	}

	bool loud = level >= LOUDNESS_MIN_SPEECH_DB && level > d->background_db + LOUDNESS_ONSET_DB;
	bool quiet = level < d->background_db + LOUDNESS_RELEASE_DB || level < LOUDNESS_MIN_SPEECH_DB;
	enum loudness_event event = LOUDNESS_NONE;

	if (!d->speech) {
		d->above = loud ? d->above + 1 : 0;
		if (d->above >= LOUDNESS_ONSET_FRAMES) {
			d->speech = true;
			d->below = 0;
			event = LOUDNESS_STARTED;
		}
	} else {
		d->below = quiet ? d->below + 1 : 0;
		if (d->below >= LOUDNESS_HANGOVER_FRAMES) {
			d->speech = false;
			d->above = 0;
			event = LOUDNESS_ENDED;
		}
	}

	/* The background follows a quieter frame at once and climbs slowly towards a louder one. */
	if (level < d->background_db) {
		d->background_db = level;
	} else {
		float step = level - d->background_db;

		d->background_db += step < LOUDNESS_RISE_DB_PER_FRAME ? step : LOUDNESS_RISE_DB_PER_FRAME;
	}
	return event;
}
