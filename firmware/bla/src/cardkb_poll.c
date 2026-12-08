/* CardKB polling plan: see cardkb_poll.h. */
#include "cardkb_poll.h"

static struct cardkb_plan read_after(uint32_t ms)
{
	return (struct cardkb_plan){.what = CARDKB_READ, .delay_ms = ms};
}

struct cardkb_plan cardkb_poll_powered(struct cardkb_poll *cp)
{
	cp->errors = 0;
	return read_after(CARDKB_BOOT_MS);
}

struct cardkb_plan cardkb_poll_result(struct cardkb_poll *cp, int err, uint8_t byte, uint32_t now_ms,
				      cardkb_key_fn key, void *ctx)
{
	if (err) {
		if (++cp->errors < CARDKB_MAX_ERRORS) {
			return read_after(cp->cycles >= CARDKB_MAX_CYCLES ? CARDKB_ABSENT_MS : CARDKB_IDLE_MS);
		}
		/* Stopped answering: a fresh start often clears a hung keyboard. Counted, so an unplugged
		 * one is tried only once a second rather than cycled for ever. */
		cp->errors = 0;
		if (cp->cycles < UINT8_MAX) {
			cp->cycles++;
		}
		return (struct cardkb_plan){.what = CARDKB_POWER_CYCLE, .delay_ms = CARDKB_OFF_MS};
	}
	cp->errors = 0;
	cp->cycles = 0;
	if (byte != 0) {
		cp->any_key = true;
		cp->last_key_at = now_ms;
		key(ctx, byte);
	}
	bool recent = cp->any_key && now_ms - cp->last_key_at < CARDKB_FAST_FOR_MS;

	return read_after(recent ? CARDKB_FAST_MS : CARDKB_IDLE_MS);
}
