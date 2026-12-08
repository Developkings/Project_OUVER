/* Matrix keypad debouncing and timing: see keyscan.h. */
#include "keyscan.h"

#include <string.h>

const char keyscan_legend[KEYSCAN_KEYS] = {
	'1', '2', '3', 'A',
	'4', '5', '6', 'B',
	'7', '8', '9', 'C',
	'*', '0', '#', 'D',
};

/* Time since [then], correct across the wrap of the 32-bit millisecond clock. */
static uint32_t since(uint32_t now, uint32_t then)
{
	return now - then;
}

void keyscan_reset(struct keyscan *ks)
{
	memset(ks, 0, sizeof(*ks));
}

static uint8_t row_bits(uint16_t keys, int row)
{
	return (keys >> (row * KEYSCAN_COLS)) & ((1u << KEYSCAN_COLS) - 1u);
}

bool keyscan_ambiguous(uint16_t keys)
{
	for (int a = 0; a < KEYSCAN_ROWS; a++) {
		for (int b = a + 1; b < KEYSCAN_ROWS; b++) {
			uint8_t shared = row_bits(keys, a) & row_bits(keys, b);

			/* Two shared columns: more than one bit set. */
			if (shared & (shared - 1u)) {
				return true;
			}
		}
	}
	return false;
}

/* Takes a settled scan: reports what changed, releases before presses. */
static void apply(struct keyscan *ks, uint16_t keys, uint32_t now, keyscan_emit_fn emit, void *ctx)
{
	uint16_t up = ks->stable & ~keys;
	uint16_t down = keys & ~ks->stable;

	for (int i = 0; i < KEYSCAN_KEYS; i++) {
		if (up & (1u << i)) {
			emit(ctx, (uint8_t)keyscan_legend[i], KEY_RELEASED);
		}
	}
	ks->held &= ~up;
	for (int i = 0; i < KEYSCAN_KEYS; i++) {
		if (down & (1u << i)) {
			ks->down_since[i] = now;
			emit(ctx, (uint8_t)keyscan_legend[i], KEY_PRESSED);
		}
	}
	ks->stable = keys;
}

bool keyscan_step(struct keyscan *ks, uint16_t raw, uint32_t now_ms, keyscan_emit_fn emit, void *ctx)
{
	if (raw != ks->candidate) {
		ks->candidate = raw;
		ks->candidate_since = now_ms;
	} else if (raw != ks->stable && since(now_ms, ks->candidate_since) >= KEYSCAN_DEBOUNCE_MS &&
		   !keyscan_ambiguous(raw)) {
		apply(ks, raw, now_ms, emit, ctx);
	}

	for (int i = 0; i < KEYSCAN_KEYS; i++) {
		uint16_t bit = 1u << i;

		if (!(ks->stable & bit)) {
			continue;
		}
		if (!(ks->held & bit)) {
			if (since(now_ms, ks->down_since[i]) >= KEYSCAN_HELD_MS) {
				ks->held |= bit;
				ks->next_repeat[i] = now_ms + KEYSCAN_REPEAT_MS;
				emit(ctx, (uint8_t)keyscan_legend[i], KEY_HELD);
			}
		} else if ((int32_t)(now_ms - ks->next_repeat[i]) >= 0) {
			ks->next_repeat[i] += KEYSCAN_REPEAT_MS;
			emit(ctx, (uint8_t)keyscan_legend[i], KEY_REPEAT);
		}
	}
	return raw != 0 || ks->stable != 0 || ks->candidate != ks->stable;
}
