/*
 * Bla CardKB polling plan (firmware/bla/src/cardkb_poll.c) with made-up I2C results and times:
 * the start-up wait, keys passed on unchanged, fast and idle polling, power cycles after failed
 * reads, a keyboard that is unplugged and plugged in again, and the wrap of the millisecond clock.
 */
#include <errno.h>
#include <string.h>
#include <zephyr/ztest.h>

#include "cardkb_poll.h"

static struct {
	int count;
	uint8_t code[32];
} keys;

static struct cardkb_poll cp;

static void record(void *ctx, uint8_t code)
{
	ARG_UNUSED(ctx);
	zassert_true(keys.count < (int)ARRAY_SIZE(keys.code));
	keys.code[keys.count++] = code;
}

static struct cardkb_plan ok(uint8_t byte, uint32_t now)
{
	return cardkb_poll_result(&cp, 0, byte, now, record, NULL);
}

static struct cardkb_plan failed(uint32_t now)
{
	/* A NACK: the keyboard is off, booting or unplugged. The byte read is junk. */
	return cardkb_poll_result(&cp, -EIO, 0x55, now, record, NULL);
}

static void before(void *f)
{
	ARG_UNUSED(f);
	memset(&cp, 0, sizeof(cp));
	memset(&keys, 0, sizeof(keys));
}

ZTEST_SUITE(cardkb, NULL, NULL, before, NULL, NULL);

ZTEST(cardkb, test_the_first_read_waits_for_the_keyboard_to_start)
{
	struct cardkb_plan p = cardkb_poll_powered(&cp);

	zassert_equal(p.what, CARDKB_READ);
	zassert_equal(p.delay_ms, CARDKB_BOOT_MS);
}

ZTEST(cardkb, test_no_key_reads_zero_and_is_polled_at_the_idle_rate)
{
	struct cardkb_plan p = ok(0, 1000);

	zassert_equal(keys.count, 0, "0 means no key");
	zassert_equal(p.what, CARDKB_READ);
	zassert_equal(p.delay_ms, CARDKB_IDLE_MS);
}

ZTEST(cardkb, test_every_key_byte_is_passed_on_unchanged)
{
	/* Letters, Enter, Backspace, Escape, an arrow (0xB4) and an Fn combination (0x80 and up). */
	static const uint8_t bytes[] = {'h', 'I', '5', ' ', 0x0D, 0x08, 0x1B, 0xB4, 0x81, 0xFF};
	uint32_t now = 1000;

	for (size_t i = 0; i < ARRAY_SIZE(bytes); i++) {
		ok(bytes[i], now);
		now += CARDKB_FAST_MS;
	}
	zassert_equal(keys.count, ARRAY_SIZE(bytes));
	zassert_mem_equal(keys.code, bytes, sizeof(bytes));
}

ZTEST(cardkb, test_polling_is_fast_for_five_seconds_after_a_key_then_idle)
{
	zassert_equal(ok('a', 1000).delay_ms, CARDKB_FAST_MS);
	zassert_equal(ok(0, 1000 + CARDKB_FAST_FOR_MS - 1).delay_ms, CARDKB_FAST_MS);
	zassert_equal(ok(0, 1000 + CARDKB_FAST_FOR_MS).delay_ms, CARDKB_IDLE_MS);
	zassert_equal(ok('b', 9000).delay_ms, CARDKB_FAST_MS, "a new key: fast again");
}

ZTEST(cardkb, test_ten_failed_reads_in_a_row_switch_the_keyboard_off_and_on)
{
	uint32_t now = 1000;

	for (int i = 1; i < CARDKB_MAX_ERRORS; i++) {
		struct cardkb_plan p = failed(now);

		zassert_equal(p.what, CARDKB_READ, "read %d", i);
		zassert_equal(p.delay_ms, CARDKB_IDLE_MS);
		now += p.delay_ms;
	}
	struct cardkb_plan p = failed(now);

	zassert_equal(p.what, CARDKB_POWER_CYCLE);
	zassert_equal(p.delay_ms, CARDKB_OFF_MS);
	zassert_equal(keys.count, 0, "a failed read is never a key");
	zassert_equal(cardkb_poll_powered(&cp).delay_ms, CARDKB_BOOT_MS);
}

ZTEST(cardkb, test_a_good_read_resets_the_error_count)
{
	uint32_t now = 1000;

	for (int round = 0; round < 3; round++) {
		for (int i = 1; i < CARDKB_MAX_ERRORS; i++) {
			zassert_equal(failed(now++).what, CARDKB_READ);
		}
		zassert_equal(ok(0, now++).what, CARDKB_READ, "one good read in between");
	}
}

ZTEST(cardkb, test_an_unplugged_keyboard_is_tried_once_a_second_and_found_again)
{
	uint32_t now = 1000;
	int cycles = 0;

	/* Unplugged: every read fails. */
	while (cycles < CARDKB_MAX_CYCLES) {
		struct cardkb_plan p = failed(now);

		if (p.what == CARDKB_POWER_CYCLE) {
			cycles++;
			p = cardkb_poll_powered(&cp);
		}
		now += p.delay_ms;
	}
	struct cardkb_plan p = failed(now);

	zassert_equal(p.what, CARDKB_READ);
	zassert_equal(p.delay_ms, CARDKB_ABSENT_MS, "slow after %d power cycles", CARDKB_MAX_CYCLES);

	/* Plugged in again: the next good read brings back normal polling and keys. */
	p = ok('x', now + 1000);
	zassert_equal(p.delay_ms, CARDKB_FAST_MS);
	zassert_equal(keys.count, 1);
	zassert_equal(failed(now + 2000).delay_ms, CARDKB_IDLE_MS, "error count and cycles reset");
}

ZTEST(cardkb, test_the_clock_may_wrap_after_a_key)
{
	uint32_t near_end = UINT32_MAX - 100;

	ok('a', near_end);
	zassert_equal(ok(0, near_end + 200).delay_ms, CARDKB_FAST_MS, "200 ms after, across the wrap");
	zassert_equal(ok(0, near_end + CARDKB_FAST_FOR_MS + 10).delay_ms, CARDKB_IDLE_MS);
}
