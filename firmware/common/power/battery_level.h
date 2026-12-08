/*
 * Battery level from the measured cell voltage, with no hardware calls (tested on native_sim).
 * A failed or impossible reading never replaces the last good level.
 */
#ifndef OUVER_BATTERY_LEVEL_H_
#define OUVER_BATTERY_LEVEL_H_

#include <stdbool.h>
#include <stdint.h>

/* Readings outside this range are taken as a fault (a loose wire, a failed ADC read). */
#define BATTERY_MIN_VALID_MV 2500
#define BATTERY_MAX_VALID_MV 4500

struct battery_level {
	bool known;
	uint8_t percent;
};

/* Percent (0 to 100) of a single Li-ion/LiPo cell at [mv] millivolts, at rest. */
uint8_t battery_percent_from_mv(int mv);

/*
 * Takes one reading: [err] is the ADC result (0 for success) and [mv] the cell voltage.
 * Returns true when the level changed, so it should be notified.
 */
bool battery_level_update(struct battery_level *b, int err, int mv);

#endif /* OUVER_BATTERY_LEVEL_H_ */
