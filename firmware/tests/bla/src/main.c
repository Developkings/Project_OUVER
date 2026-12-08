/*
 * Bla keyboard controller (firmware/bla/src/controller.c) with fake Bluetooth and hardware: KEY
 * packets checked against the shared vectors, keys with no phone, passkey entry on both keyboards,
 * keyboard power, refusals of what a keyboard cannot do, the INFO packet and who may write.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <zephyr/ztest.h>

#include "controller.h"

static struct {
	int notifies;
	uint8_t last[32];
	size_t last_len;
	int entries;
	unsigned int passkey;
	int cancels;
	int power_on;
	int power_off;
	int wakes;
	int digits;
	int rejected;
} fake;

static int f_notify(const uint8_t *p, size_t len)
{
	fake.notifies++;
	fake.last_len = MIN(len, sizeof(fake.last));
	memcpy(fake.last, p, fake.last_len);
	return 0;
}

static void f_passkey_entry(unsigned int passkey)
{
	fake.entries++;
	fake.passkey = passkey;
}

static void f_passkey_cancel(void)
{
	fake.cancels++;
}

static void f_power(bool on)
{
	if (on) {
		fake.power_on++;
	} else {
		fake.power_off++;
	}
}

static void f_wake(void)
{
	fake.wakes++;
}

static void f_feedback(enum bla_feedback what)
{
	if (what == BLA_FB_DIGIT) {
		fake.digits++;
	} else {
		fake.rejected++;
	}
}

static const struct bla_ops ops = {
	.notify = f_notify,
	.passkey_entry = f_passkey_entry,
	.passkey_cancel = f_passkey_cancel,
	.keyboard_power = f_power,
	.wake = f_wake,
	.feedback = f_feedback,
};

/* Starts a keyboard of [kind] connected at [packet_size]. */
static void start(uint8_t kind, size_t packet_size)
{
	bla_init(&ops, kind);
	bla_connected(packet_size);
	memset(&fake, 0, sizeof(fake));
}

static void before(void *f)
{
	ARG_UNUSED(f);
	start(OUVER_KIND_T9, 244);
}

ZTEST_SUITE(bla, NULL, NULL, before, NULL, NULL);

/* ---- Shared vectors (tests/protocol/vectors.tsv) ------------------------------------------ */

static const char vectors[] = {
#include "vectors.tsv.inc"
	0,
};

/* Reads the packet hex of the vector line [name] into [out]; returns its length. */
static size_t vector_packet(const char *name, uint8_t *out, size_t cap)
{
	char key[40];

	snprintf(key, sizeof(key), "\n%s\t", name);
	const char *line = strstr(vectors, key);

	zassert_not_null(line, "vector %s missing", name);
	const char *hex = strchr(line + strlen(key), '\t') + 1; /* skip the packet size column */
	size_t n = 0;

	while (hex[0] != '\t' && n < cap) {
		char byte[3] = {hex[0], hex[1], 0};

		out[n++] = (uint8_t)strtoul(byte, NULL, 16);
		hex += 2;
	}
	return n;
}

/* The last notification equals the vector except for the message id, which counts per sender. */
static void assert_matches_vector(const char *name)
{
	uint8_t want[16];
	size_t n = vector_packet(name, want, sizeof(want));

	zassert_equal(fake.last_len, n, "%s: length %zu, want %zu", name, fake.last_len, n);
	want[2] = fake.last[2];
	zassert_mem_equal(fake.last, want, n, "%s differs", name);
}

ZTEST(bla, test_a_keypad_key_is_the_shared_key_t9_packet)
{
	bla_key('5', KEY_PRESSED);
	zassert_equal(fake.notifies, 1);
	assert_matches_vector("key_t9");
}

ZTEST(bla, test_a_cardkb_key_is_the_shared_key_cardkb_packet)
{
	start(OUVER_KIND_CARDKB, 244);
	bla_key(0xB4, KEY_HELD);
	assert_matches_vector("key_cardkb");
}

ZTEST(bla, test_each_key_event_gets_the_next_message_id_and_one_packet)
{
	static const enum key_action actions[] = {KEY_PRESSED, KEY_HELD, KEY_REPEAT, KEY_RELEASED};

	start(OUVER_KIND_T9, OUVER_MIN_PACKET); /* the smallest link still carries a key */
	bla_key('A', KEY_PRESSED);
	uint8_t first = fake.last[2];

	for (int i = 0; i < 300; i++) {
		bla_key('A', actions[i % 4]);
		zassert_equal(fake.last_len, 7);
		zassert_equal(fake.last[2], (uint8_t)(first + 1 + i), "id %d", fake.last[2]);
		zassert_equal(fake.last[3], OUVER_LAST_FRAGMENT);
		zassert_equal(fake.last[6], actions[i % 4]);
	}
	zassert_equal(fake.notifies, 301, "no key lost or doubled; ids wrap from 255 to 0");
}

ZTEST(bla, test_a_key_with_no_phone_sends_nothing_and_wakes_advertising)
{
	bla_disconnected();
	bla_key('2', KEY_PRESSED);
	bla_key('2', KEY_HELD);
	bla_key('2', KEY_RELEASED);
	zassert_equal(fake.notifies, 0);
	zassert_equal(fake.wakes, 1, "only the press wakes");
}

/* ---- Keyboard power ------------------------------------------------------------------------ */

ZTEST(bla, test_the_keyboard_is_powered_only_while_a_phone_is_connected)
{
	bla_disconnected();
	zassert_equal(fake.power_off, 1);
	bla_connected(244);
	zassert_equal(fake.power_on, 1);
}

/* ---- Passkey entry ---------------------------------------------------------------------------- */

static void type(const char *keys)
{
	for (const char *k = keys; *k; k++) {
		bla_key((uint8_t)*k, KEY_PRESSED);
		bla_key((uint8_t)*k, KEY_RELEASED);
	}
}

ZTEST(bla, test_the_keypad_types_the_passkey_and_hash_sends_it)
{
	bla_passkey_requested();
	zassert_true(bla_in_passkey_entry());
	type("012345#");
	zassert_equal(fake.entries, 1);
	zassert_equal(fake.passkey, 12345, "leading zero kept as a digit");
	zassert_equal(fake.digits, 6);
	zassert_equal(fake.notifies, 0, "passkey digits and the confirm release are never sent as keys");
	/* Keys typed while Android finishes pairing go nowhere. */
	type("77#");
	zassert_equal(fake.notifies, 0);
	zassert_equal(fake.entries, 1, "sent once");
	zassert_true(bla_in_passkey_entry());
	bla_pairing_ended();
	zassert_false(bla_in_passkey_entry());
	type("8");
	zassert_equal(fake.notifies, 2, "keys again after pairing");
}

ZTEST(bla, test_a_deletes_a_digit_and_short_or_long_passkeys_are_not_sent)
{
	bla_passkey_requested();
	type("12399");
	type("AA");      /* delete both 9s */
	type("#");       /* only 3 digits */
	zassert_equal(fake.entries, 0);
	zassert_equal(fake.rejected, 1);
	type("4567");    /* 7th digit is refused */
	zassert_equal(fake.rejected, 2);
	type("#");
	zassert_equal(fake.entries, 1);
	zassert_equal(fake.passkey, 123456);
}

ZTEST(bla, test_d_cancels_pairing_and_held_keys_type_nothing)
{
	bla_passkey_requested();
	bla_key('7', KEY_HELD);
	bla_key('7', KEY_REPEAT);
	zassert_equal(fake.digits, 0, "only presses type");
	type("D");
	zassert_equal(fake.cancels, 1);
	zassert_equal(fake.entries, 0);
	type("123456#");
	zassert_equal(fake.entries, 0, "nothing sent after a cancel");
	zassert_equal(fake.notifies, 0);
}

ZTEST(bla, test_the_cardkb_uses_enter_backspace_and_escape)
{
	start(OUVER_KIND_CARDKB, 244);
	bla_passkey_requested();
	type("9876543");          /* 7th digit refused */
	bla_key(CARDKB_BACKSPACE, KEY_PRESSED);
	type("2");
	type("#");                /* '#' is a plain character on the CardKB: ignored here */
	zassert_equal(fake.entries, 0);
	bla_key(CARDKB_ENTER, KEY_PRESSED);
	zassert_equal(fake.entries, 1);
	zassert_equal(fake.passkey, 987652);

	bla_passkey_requested();
	bla_key(CARDKB_ESCAPE, KEY_PRESSED);
	zassert_equal(fake.cancels, 1);
}

ZTEST(bla, test_keys_are_keys_again_when_pairing_ends_or_the_link_drops)
{
	bla_passkey_requested();
	type("12");
	bla_pairing_ended();
	bla_key('3', KEY_PRESSED);
	zassert_equal(fake.notifies, 1, "a key after pairing ended");

	bla_passkey_requested();
	bla_disconnected();
	zassert_false(bla_in_passkey_entry());
	bla_connected(244);
	bla_key('4', KEY_PRESSED);
	zassert_equal(fake.notifies, 2);
	zassert_equal(fake.entries, 0);
}

ZTEST(bla, test_a_new_request_starts_the_passkey_afresh)
{
	bla_passkey_requested();
	type("999");
	bla_passkey_requested();
	type("111111#");
	zassert_equal(fake.passkey, 111111);
}

/* ---- What the phone writes -------------------------------------------------------------------- */

static void write(const uint8_t *p, size_t len)
{
	bla_control_write(p, len);
}

#define WRITE(...)                                                                                 \
	do {                                                                                       \
		const uint8_t pkt_[] = {__VA_ARGS__};                                              \
		write(pkt_, sizeof(pkt_));                                                         \
	} while (0)

static void assert_refused(uint8_t type, uint8_t id, uint8_t reason)
{
	zassert_equal(fake.last_len, 7, "REFUSED is 4 + 3 bytes");
	zassert_equal(fake.last[0], OUVER_VERSION);
	zassert_equal(fake.last[1], OUVER_REFUSED);
	zassert_equal(fake.last[3], OUVER_LAST_FRAGMENT);
	zassert_equal(fake.last[4], type, "refused type");
	zassert_equal(fake.last[5], id, "refused id");
	zassert_equal(fake.last[6], reason, "reason %d, want %d", fake.last[6], reason);
}

ZTEST(bla, test_pages_and_clear_are_refused_as_not_supported)
{
	WRITE(1, OUVER_PAGE, 3, 0x80, 2, 0, 0, 'h', 'i', '\n');
	assert_refused(OUVER_PAGE, 3, OUVER_NOT_SUPPORTED);
	WRITE(1, OUVER_CLEAR, 4, 0x80);
	assert_refused(OUVER_CLEAR, 4, OUVER_NOT_SUPPORTED);
}

ZTEST(bla, test_mode_off_is_accepted_and_a_microphone_mode_is_refused)
{
	WRITE(1, OUVER_MODE, 5, 0x80, OUVER_MIC_OFF, 0);
	WRITE(1, OUVER_MODE, 6, 0x80, OUVER_MIC_OFF, 1); /* keep-display-on: nothing to keep on */
	zassert_equal(fake.notifies, 0, "mic off is fine");
	WRITE(1, OUVER_MODE, 7, 0x80, OUVER_MIC_DETECT, 0);
	assert_refused(OUVER_MODE, 7, OUVER_NOT_SUPPORTED);
	WRITE(1, OUVER_MODE, 8, 0x80, OUVER_MIC_STREAM, 0);
	assert_refused(OUVER_MODE, 8, OUVER_NOT_SUPPORTED);
	WRITE(1, OUVER_MODE, 9, 0x80, 3, 0);
	assert_refused(OUVER_MODE, 9, OUVER_BAD_PAYLOAD);
}

ZTEST(bla, test_bad_packets_are_refused_with_their_reason)
{
	WRITE(2, OUVER_MODE, 1, 0x80, 0, 0);
	assert_refused(OUVER_MODE, 1, OUVER_WRONG_VERSION);
	WRITE(1, OUVER_KEY, 2, 0x80, 0, '5', 1); /* a device-to-phone type */
	assert_refused(OUVER_KEY, 2, OUVER_UNKNOWN_TYPE);
	WRITE(1, 0x7F, 3, 0x80);
	assert_refused(0x7F, 3, OUVER_UNKNOWN_TYPE);
	/* Fragment 1 of a message whose fragment 0 never came. */
	WRITE(1, OUVER_PAGE, 4, 0x81, 'x');
	assert_refused(OUVER_PAGE, 4, OUVER_DAMAGED);
	/* A message cut by a lost link is dropped, not finished by the next connection. */
	WRITE(1, OUVER_PAGE, 5, 0x00, 0, 0, 0);
	bla_disconnected();
	bla_connected(244);
	fake.last_len = 0;
	WRITE(1, OUVER_PAGE, 5, 0x81, 'y', '\n');
	assert_refused(OUVER_PAGE, 5, OUVER_DAMAGED);
}

ZTEST(bla, test_nothing_is_sent_with_no_phone)
{
	bla_disconnected();
	WRITE(1, OUVER_CLEAR, 1, 0x80);
	zassert_equal(fake.notifies, 0);
}

/* ---- INFO and security --------------------------------------------------------------------- */

static void assert_info(uint8_t kind)
{
	uint8_t packet[32];
	struct ouver_msg msg;
	size_t n = bla_info_packet(packet, sizeof(packet));

	zassert_true(n > OUVER_HEADER_SIZE && n <= OUVER_MIN_PACKET, "one small packet");
	zassert_equal(packet[1], OUVER_INFO);
	zassert_equal(packet[3], OUVER_LAST_FRAGMENT);
	zassert_equal(ouver_decode(OUVER_INFO, packet + 4, n - 4, &msg), OUVER_OK);
	zassert_equal(msg.info.kind, kind);
	zassert_equal(msg.info.firmware[0], FIRMWARE_MAJOR);
	zassert_equal(msg.info.firmware[1], FIRMWARE_MINOR);
	zassert_equal(msg.info.columns, 0, "no display");
	zassert_equal(msg.info.rows, 0);
	zassert_equal(msg.info.width, 0);
	zassert_equal(msg.info.features, OUVER_FEATURE_KEYS, "keys only: no display, no microphone");
	zassert_equal(bla_info_packet(packet, 8), 0, "too small a buffer gives nothing");
}

ZTEST(bla, test_info_says_which_keyboard_and_keys_only)
{
	assert_info(OUVER_KIND_T9);
	start(OUVER_KIND_CARDKB, 244);
	assert_info(OUVER_KIND_CARDKB);
}

ZTEST(bla, test_only_the_bonded_phone_on_a_secure_link_may_write)
{
	zassert_true(bla_write_allowed(4, true));
	zassert_false(bla_write_allowed(4, false), "not bonded");
	zassert_false(bla_write_allowed(3, true), "legacy pairing");
	zassert_false(bla_write_allowed(1, true), "no encryption");
}
