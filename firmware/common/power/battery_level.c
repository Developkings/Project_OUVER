/* Battery level from the cell voltage: see battery_level.h. */
#include "battery_level.h"

#include <stddef.h>

/*
 * A typical LiPo discharge curve at light load. Approximate: H1 checks it against the real cell,
 * and only the shape matters to the user (full, half, low).
 */
static const struct {
	int mv;
	uint8_t percent;
} curve[] = {
	{4200, 100}, {4100, 90}, {4000, 80}, {3920, 70}, {3870, 60}, {3830, 50},
	{3790, 40},  {3750, 30}, {3710, 20}, {3670, 10}, {3600, 5},  {3300, 0},
};

uint8_t battery_percent_from_mv(int mv)
{
	const size_t n = sizeof(curve) / sizeof(curve[0]);

	if (mv >= curve[0].mv) {
		return 100;
	}
	for (size_t i = 1; i < n; i++) {
		if (mv >= curve[i].mv) {
			int span = curve[i - 1].mv - curve[i].mv;
			int above = mv - curve[i].mv;

			return (uint8_t)(curve[i].percent + (curve[i - 1].percent - curve[i].percent) * above / span);
		}
	}
	return 0;
}

bool battery_level_update(struct battery_level *b, int err, int mv)
{
	if (err != 0 || mv < BATTERY_MIN_VALID_MV || mv > BATTERY_MAX_VALID_MV) {
		return false;
	}
	uint8_t percent = battery_percent_from_mv(mv);
	bool changed = !b->known || percent != b->percent;

	b->known = true;
	b->percent = percent;
	return changed;
}
