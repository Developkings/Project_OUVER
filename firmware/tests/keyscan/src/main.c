/*
 * Bla T9 keypad scan (firmware/bla/src/keyscan.c) with made-up scans and times: debouncing, the
 * key legend, held and repeat timing, two keys at once, ghost rejection, when scanning may stop,
 * and the wrap of the millisecond clock.
 */
#include <string.h>
#include <zephyr/ztest.h>

#include "keyscan.h"

#define MAX_EVENTS 64

static struct {
	int count;
	uint8_t code[MAX_EVENTS];
	uint8_t action[MAX_EVENTS];
} ev;

static struct keyscan ks;
static uint32_t now;

static void record(void *ctx, uint8_t code, enum key_action action)
{
	ARG_UNUSED(ctx);
	zassert_true(ev.count < MAX_EVENTS, "too many events");
	ev.code[ev.count] = code;
	ev.action[ev.count] = (uint8_t)action;
	ev.count++;
}

/* Feeds [raw] once per scan period for [ms] milliseconds; returns the last keep-scanning answer. */
static bool hold_raw(uint16_t raw, uint32_t ms)
{
	bool more = true;

	for (uint32_t t = 0; t < ms; t += KEYSCAN_PERIOD_MS) {
		more = keyscan_step(&ks, raw, now, record, NULL);
		now += KEYSCAN_PERIOD_MS;
	}
	return more;
}

static int count(uint8_t code, enum key_action action)
{
	int n = 0;

	for (int i = 0; i < ev.count; i++) {
		n += ev.code[i] == code && ev.action[i] == action;
	}
	return n;
}

static void before(void *f)
{
	ARG_UNUSED(f);
	keyscan_reset(&ks);
	memset(&ev, 0, sizeof(ev));
	now = 1000;
}

ZTEST_SUITE(keyscan, NULL, NULL, before, NULL, NULL);

#define KEY_5 KEYSCAN_BIT(1, 1)

ZTEST(keyscan, test_a_bouncing_press_gives_one_press_and_one_release)
{
	/* Contact bounce: closed, open, closed, open, then closed for good. */
	static const uint16_t bounce[] = {KEY_5, 0, KEY_5, 0, KEY_5};

	for (size_t i = 0; i < ARRAY_SIZE(bounce); i++) {
		keyscan_step(&ks, bounce[i], now, record, NULL);
		now += KEYSCAN_PERIOD_MS;
	}
	zassert_equal(ev.count, 0, "nothing while the contact bounces");
	hold_raw(KEY_5, 40);
	zassert_equal(ev.count, 1);
	zassert_equal(ev.code[0], '5');
	zassert_equal(ev.action[0], KEY_PRESSED);

	/* Release with bounce. */
	keyscan_step(&ks, 0, now, record, NULL);
	now += KEYSCAN_PERIOD_MS;
	keyscan_step(&ks, KEY_5, now, record, NULL);
	now += KEYSCAN_PERIOD_MS;
	hold_raw(0, 40);
	zassert_equal(ev.count, 2, "one release, got %d events", ev.count);
	zassert_equal(ev.action[1], KEY_RELEASED);
}

ZTEST(keyscan, test_a_glitch_shorter_than_the_debounce_time_is_no_key)
{
	hold_raw(KEY_5, KEYSCAN_DEBOUNCE_MS - KEYSCAN_PERIOD_MS);
	hold_raw(0, 100);
	zassert_equal(ev.count, 0, "a 10 ms glitch is not a key");
}

ZTEST(keyscan, test_every_key_has_its_legend)
{
	static const char *const want = "123A456B789C*0#D";

	for (int r = 0; r < KEYSCAN_ROWS; r++) {
		for (int c = 0; c < KEYSCAN_COLS; c++) {
			memset(&ev, 0, sizeof(ev));
			hold_raw(KEYSCAN_BIT(r, c), 30);
			hold_raw(0, 30);
			zassert_equal(ev.count, 2, "row %d col %d", r, c);
			zassert_equal(ev.code[0], want[r * KEYSCAN_COLS + c], "row %d col %d gave %c", r, c,
				      ev.code[0]);
		}
	}
}

ZTEST(keyscan, test_a_held_key_is_held_at_600_ms_then_repeats_every_150_ms)
{
	uint32_t start = now;

	/* Down for 1200 ms measured from the first scan that saw it. */
	hold_raw(KEYSCAN_BIT(0, 3), 1200);
	uint32_t pressed_at = start + KEYSCAN_DEBOUNCE_MS;

	zassert_equal(count('A', KEY_PRESSED), 1);
	zassert_equal(count('A', KEY_HELD), 1);
	/* Held at pressed + 600 ms, repeats at +150, +300, ... until 1200 ms after the first scan. */
	int repeats = (int)((start + 1200 - KEYSCAN_PERIOD_MS - (pressed_at + KEYSCAN_HELD_MS)) /
			    KEYSCAN_REPEAT_MS);
	zassert_equal(count('A', KEY_REPEAT), repeats, "repeats %d, want %d", count('A', KEY_REPEAT),
		      repeats);
	zassert_equal(ev.action[1], KEY_HELD, "held comes before any repeat");

	int before_release = ev.count;

	hold_raw(0, 400);
	zassert_equal(ev.count, before_release + 1, "the release, and no repeat after it");
	zassert_equal(ev.action[ev.count - 1], KEY_RELEASED);
}

ZTEST(keyscan, test_a_tap_shorter_than_600_ms_is_never_held)
{
	hold_raw(KEY_5, 500);
	hold_raw(0, 50);
	zassert_equal(count('5', KEY_HELD), 0);
	zassert_equal(count('5', KEY_REPEAT), 0);
	zassert_equal(ev.count, 2);
}

ZTEST(keyscan, test_two_keys_at_once_are_both_reported)
{
	uint16_t two = KEYSCAN_BIT(0, 0) | KEYSCAN_BIT(2, 2); /* 1 and 9: no shared row or column */

	hold_raw(two, 30);
	zassert_equal(count('1', KEY_PRESSED), 1);
	zassert_equal(count('9', KEY_PRESSED), 1);
	hold_raw(KEYSCAN_BIT(2, 2), 30);
	zassert_equal(count('1', KEY_RELEASED), 1);
	zassert_equal(count('9', KEY_RELEASED), 0, "9 still down");
}

ZTEST(keyscan, test_a_release_and_a_press_in_one_scan_report_the_release_first)
{
	hold_raw(KEYSCAN_BIT(0, 0), 30);
	/* Fast typing: 1 lets go and 2 goes down between two scans. */
	hold_raw(KEYSCAN_BIT(0, 1), 30);
	zassert_equal(ev.count, 3);
	zassert_equal(ev.code[1], '1');
	zassert_equal(ev.action[1], KEY_RELEASED);
	zassert_equal(ev.code[2], '2');
	zassert_equal(ev.action[2], KEY_PRESSED);
}

ZTEST(keyscan, test_four_corners_are_ambiguous_and_not_taken)
{
	/* 1, 2 and 4 pressed: on a keypad without diodes 5 reads as closed too. */
	uint16_t l_shape = KEYSCAN_BIT(0, 0) | KEYSCAN_BIT(0, 1) | KEYSCAN_BIT(1, 0);
	uint16_t with_ghost = l_shape | KEYSCAN_BIT(1, 1);

	zassert_false(keyscan_ambiguous(l_shape));
	zassert_true(keyscan_ambiguous(with_ghost));
	zassert_true(keyscan_ambiguous(KEYSCAN_BIT(0, 2) | KEYSCAN_BIT(0, 3) | KEYSCAN_BIT(3, 2) |
				       KEYSCAN_BIT(3, 3)));
	zassert_false(keyscan_ambiguous(0));
	zassert_false(keyscan_ambiguous(KEYSCAN_BIT(0, 0) | KEYSCAN_BIT(1, 1)));

	hold_raw(KEYSCAN_BIT(0, 0), 30);
	hold_raw(with_ghost, 100);
	zassert_equal(ev.count, 1, "only 1; the ambiguous scan adds nothing");
	zassert_equal(count('5', KEY_PRESSED), 0, "no ghost 5");
	/* Back to one key: no phantom release or press. */
	hold_raw(KEYSCAN_BIT(0, 0), 30);
	zassert_equal(ev.count, 1);
}

ZTEST(keyscan, test_scanning_stops_only_when_every_key_is_up_and_settled)
{
	zassert_true(hold_raw(KEY_5, 30), "a key is down");
	zassert_true(keyscan_step(&ks, 0, now, record, NULL), "the release is still settling");
	now += KEYSCAN_PERIOD_MS;
	zassert_false(hold_raw(0, 30), "all up and settled");
	/* A scan that finds nothing at all (the wake-up was a glitch) stops at once. */
	keyscan_reset(&ks);
	zassert_false(keyscan_step(&ks, 0, now, record, NULL));
}

ZTEST(keyscan, test_the_clock_may_wrap_while_a_key_is_down)
{
	now = UINT32_MAX - 300;
	hold_raw(KEY_5, 700);
	zassert_equal(count('5', KEY_PRESSED), 1);
	zassert_equal(count('5', KEY_HELD), 1, "held across the wrap");
	zassert_true(count('5', KEY_REPEAT) <= 1, "no burst of repeats at the wrap");
}
