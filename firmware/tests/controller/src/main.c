/*
 * The display's message handling with fake hardware: what is shown, what is refused and why,
 * the idle timers (link interval, display off), MODE, speech events, who may write, the INFO
 * packet and battery readings that fail.
 */
#include <string.h>
#include <zephyr/kernel.h>
#include <zephyr/ztest.h>

#include "battery_level.h"
#include "controller.h"

static struct {
	int shows;
	int display_offs;
	int active_on;
	int active_off;
	bool active;
	bool mic;
	int notifies;
	uint8_t last[32];
	size_t last_len;
	struct screen shown;
} fake;

static void f_show(const struct screen *scr)
{
	fake.shows++;
	fake.shown = *scr;
}

static void f_display_off(void)
{
	fake.display_offs++;
}

static void f_link_active(bool on)
{
	fake.active = on;
	if (on) {
		fake.active_on++;
	} else {
		fake.active_off++;
	}
}

static void f_mic_power(bool on)
{
	fake.mic = on;
}

static int f_notify(const uint8_t *p, size_t len)
{
	fake.notifies++;
	fake.last_len = MIN(len, sizeof(fake.last));
	memcpy(fake.last, p, fake.last_len);
	return 0;
}

/* Audio notifications, kept apart from the Events ones. */
static struct {
	int count;
	uint8_t last[256];
	size_t last_len;
} audio;

static int f_notify_audio(const uint8_t *p, size_t len)
{
	audio.count++;
	audio.last_len = MIN(len, sizeof(audio.last));
	memcpy(audio.last, p, audio.last_len);
	return 0;
}

static const struct ctrl_ops ops = {
	.show = f_show,
	.display_off = f_display_off,
	.link_active = f_link_active,
	.mic_power = f_mic_power,
	.notify = f_notify,
	.notify_audio = f_notify_audio,
};

static void *setup(void)
{
	ctrl_init(&ops);
	return NULL;
}

static void before(void *f)
{
	ARG_UNUSED(f);
	ctrl_disconnected();
	k_sleep(K_MSEC(CTRL_DISPLAY_IDLE_MS + 1000)); /* let the last test's timers run out */
	memset(&fake, 0, sizeof(fake));
	memset(&audio, 0, sizeof(audio));
	ctrl_connected(244);
}

static void write(const uint8_t *p, size_t len)
{
	ctrl_control_write(p, len);
}

#define WRITE(...)                                                                                 \
	do {                                                                                       \
		const uint8_t pkt_[] = {__VA_ARGS__};                                              \
		write(pkt_, sizeof(pkt_));                                                         \
	} while (0)

/* The last notification was REFUSED of (type, id) for [reason]. */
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

#define HELLO_PAGE 1, OUVER_PAGE, 3, 0x80, 0, 0, 0, 'H', 'i', '\n'

ZTEST(controller, test_a_page_is_shown_with_a_short_interval_then_goes_idle)
{
	WRITE(HELLO_PAGE);
	zassert_equal(fake.shows, 1);
	zassert_true(fake.active, "short interval while pages flow");
	zassert_equal(fake.notifies, 0, "nothing refused");

	k_sleep(K_MSEC(CTRL_ACTIVE_HOLD_MS + 100));
	zassert_false(fake.active, "long interval after the quiet time");
	zassert_equal(fake.display_offs, 0, "still showing");

	k_sleep(K_MSEC(CTRL_DISPLAY_IDLE_MS - CTRL_ACTIVE_HOLD_MS));
	zassert_equal(fake.display_offs, 1, "display off when idle");
}

ZTEST(controller, test_each_new_page_restarts_the_idle_time)
{
	WRITE(HELLO_PAGE);
	k_sleep(K_MSEC(CTRL_DISPLAY_IDLE_MS - 1000));
	WRITE(HELLO_PAGE);
	k_sleep(K_MSEC(CTRL_DISPLAY_IDLE_MS - 1000));
	zassert_equal(fake.display_offs, 0);
	k_sleep(K_MSEC(2000));
	zassert_equal(fake.display_offs, 1);
}

ZTEST(controller, test_keep_display_on_stops_the_display_turning_off)
{
	WRITE(1, OUVER_MODE, 1, 0x80, OUVER_MIC_OFF, 1);
	WRITE(HELLO_PAGE);
	k_sleep(K_MSEC(CTRL_DISPLAY_IDLE_MS * 2));
	zassert_equal(fake.display_offs, 0);
	zassert_true(ctrl_keep_display_on());
	/* Turning it back off lets the idle time run again. */
	WRITE(1, OUVER_MODE, 2, 0x80, OUVER_MIC_OFF, 0);
	k_sleep(K_MSEC(CTRL_DISPLAY_IDLE_MS + 100));
	zassert_equal(fake.display_offs, 1);
}

ZTEST(controller, test_clear_blanks_and_turns_the_display_off)
{
	WRITE(HELLO_PAGE);
	WRITE(1, OUVER_CLEAR, 4, 0x80);
	zassert_equal(fake.display_offs, 1);
	for (size_t i = 0; i < SCREEN_FB_SIZE; i++) {
		zassert_equal(fake.shown.fb[i], 0);
	}
}

ZTEST(controller, test_malformed_packets_are_refused_with_their_reason)
{
	/* Invalid UTF-8: half an é. */
	WRITE(1, OUVER_PAGE, 9, 0x80, 0, 0, 0, 'c', 'a', 'f', 0xC3, '\n');
	assert_refused(OUVER_PAGE, 9, OUVER_BAD_PAYLOAD);
	/* Another protocol version. */
	WRITE(2, OUVER_PAGE, 10, 0x80, 0, 0, 0);
	assert_refused(OUVER_PAGE, 10, OUVER_WRONG_VERSION);
	/* A type that does not exist. */
	WRITE(1, 0x7F, 11, 0x80);
	assert_refused(0x7F, 11, OUVER_UNKNOWN_TYPE);
	/* A device-to-phone type written to the device. */
	WRITE(1, OUVER_SPEECH, 12, 0x80, 1);
	assert_refused(OUVER_SPEECH, 12, OUVER_UNKNOWN_TYPE);
	/* Shorter than the header. */
	WRITE(1, OUVER_PAGE);
	assert_refused(0, 0, OUVER_DAMAGED);
	/* A label length past the end. */
	WRITE(1, OUVER_PAGE, 13, 0x80, 0, 0, 33, 'A');
	assert_refused(OUVER_PAGE, 13, OUVER_BAD_PAYLOAD);
	zassert_equal(fake.shows, 0, "nothing refused is shown");
	zassert_equal(fake.notifies, 6);
}

ZTEST(controller, test_an_oversized_message_is_refused_as_too_long)
{
	uint8_t packet[244];

	memset(packet, 'a', sizeof(packet));
	packet[0] = 1;
	packet[1] = OUVER_PAGE;
	packet[2] = 20;
	packet[4] = 0; /* kind */
	packet[5] = 0;
	packet[6] = 0;
	/* Five full packets carry 5 x 240 = 1200 bytes, more than 1024. */
	for (int k = 0; k < 5; k++) {
		packet[3] = (uint8_t)k;
		write(packet, sizeof(packet));
	}
	assert_refused(OUVER_PAGE, 20, OUVER_TOO_LONG);
	zassert_equal(fake.shows, 0);
}

ZTEST(controller, test_fragments_out_of_order_are_refused_as_damaged)
{
	WRITE(1, OUVER_PAGE, 21, 0x00, 0, 0, 0, 'a');
	WRITE(1, OUVER_PAGE, 21, 0x82, 'b', '\n');
	assert_refused(OUVER_PAGE, 21, OUVER_DAMAGED);
	zassert_equal(fake.shows, 0);
}

ZTEST(controller, test_a_dropped_link_drops_the_unfinished_message)
{
	WRITE(1, OUVER_PAGE, 22, 0x00, 0, 0, 0, 'a');
	ctrl_disconnected();
	ctrl_connected(244);
	WRITE(1, OUVER_PAGE, 22, 0x81, '\n');
	assert_refused(OUVER_PAGE, 22, OUVER_DAMAGED);
	zassert_equal(fake.shows, 0);
}

ZTEST(controller, test_speech_events_flow_only_in_detect_mode)
{
	ctrl_speech(true);
	zassert_equal(fake.notifies, 0, "mic off: no events");

	WRITE(1, OUVER_MODE, 5, 0x80, OUVER_MIC_DETECT, 0);
	zassert_true(fake.mic, "microphone powered while listening");
	ctrl_speech(true);
	zassert_equal(fake.notifies, 1);
	zassert_equal(fake.last_len, 5);
	zassert_equal(fake.last[1], OUVER_SPEECH);
	zassert_equal(fake.last[3], OUVER_LAST_FRAGMENT);
	zassert_equal(fake.last[4], 1);
	uint8_t first_id = fake.last[2];

	ctrl_speech(false);
	zassert_equal(fake.last[4], 0);
	zassert_equal(fake.last[2], (uint8_t)(first_id + 1), "the message number counts up");

	WRITE(1, OUVER_MODE, 6, 0x80, OUVER_MIC_OFF, 0);
	zassert_false(fake.mic, "microphone off again");
}

/* One AUDIO block of 320 samples, as audio_stream.c makes them. */
static const uint8_t codes_320[160] = {0x21, 0x43};
static const struct ouver_audio block_320 = {
	.sequence = 513, .predictor = -300, .step_index = 20, .sample_count = 319, .codes = codes_320,
	.codes_len = 160};

ZTEST(controller, test_stream_mode_sends_audio_blocks_as_single_packets)
{
	WRITE(1, OUVER_MODE, 7, 0x80, OUVER_MIC_STREAM, 0);
	zassert_equal(fake.notifies, 0, "stream accepted at a 244-byte packet");
	zassert_true(fake.mic, "the microphone is on");
	zassert_equal(ctrl_mic_mode(), OUVER_MIC_STREAM);
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 1);
	zassert_equal(audio.last_len, OUVER_HEADER_SIZE + OUVER_AUDIO_HEADER + 160);
	zassert_equal(audio.last[1], OUVER_AUDIO);
	zassert_equal(audio.last[3], OUVER_LAST_FRAGMENT, "always one fragment");
	zassert_equal(audio.last[4] | (audio.last[5] << 8), 513, "sequence");
	zassert_equal(audio.last[6], OUVER_AUDIO_CODEC_IMA);
	zassert_equal((int16_t)(audio.last[7] | (audio.last[8] << 8)), -300, "predictor");
	zassert_equal(audio.last[9], 20, "step index");
	zassert_equal(audio.last[10] | (audio.last[11] << 8), 319, "sample count");
	zassert_equal(audio.last[12], 0x21);
	zassert_true(fake.active, "short interval while audio flows");
	int asked = fake.active_on;

	ctrl_audio(&block_320);
	zassert_equal(fake.active_on, asked, "the short interval is asked for once per burst");
	k_sleep(K_MSEC(CTRL_ACTIVE_HOLD_MS + 100));
	zassert_false(fake.active, "long interval after the hold");
	zassert_equal(fake.notifies, 0, "no SPEECH events in stream mode");
	ctrl_speech(true);
	zassert_equal(fake.notifies, 0, "no SPEECH events in stream mode");
}

ZTEST(controller, test_no_audio_leaves_the_board_unless_mode_is_stream)
{
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 0, "mic off");
	WRITE(1, OUVER_MODE, 7, 0x80, OUVER_MIC_DETECT, 0);
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 0, "detect mode");
	WRITE(1, OUVER_MODE, 8, 0x80, OUVER_MIC_STREAM, 0);
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 1, "stream mode");
	zassert_true(fake.mic, "detect to stream keeps the microphone on");
	WRITE(1, OUVER_MODE, 9, 0x80, OUVER_MIC_OFF, 0);
	zassert_false(fake.mic);
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 1, "off again");
	WRITE(1, OUVER_MODE, 10, 0x80, OUVER_MIC_STREAM, 0);
	ctrl_disconnected();
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 1, "nothing after the link dropped");
	ctrl_connected(244);
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 1, "a new connection starts with the microphone off");
}

ZTEST(controller, test_stream_mode_is_refused_on_a_small_link)
{
	ctrl_set_packet_size(OUVER_MIN_PACKET);
	WRITE(1, OUVER_MODE, 7, 0x80, OUVER_MIC_STREAM, 0);
	assert_refused(OUVER_MODE, 7, OUVER_NOT_SUPPORTED);
	zassert_false(fake.mic);
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 0);
	/* MODE mic 3 does not exist at all. */
	WRITE(1, OUVER_MODE, 8, 0x80, 3, 0);
	assert_refused(OUVER_MODE, 8, OUVER_BAD_PAYLOAD);
	/* The link shrinks while streaming: blocks no longer fit and are not sent. */
	ctrl_set_packet_size(244);
	WRITE(1, OUVER_MODE, 9, 0x80, OUVER_MIC_STREAM, 0);
	ctrl_set_packet_size(100);
	ctrl_audio(&block_320);
	zassert_equal(audio.count, 0);
}

ZTEST(controller, test_a_new_connection_starts_with_the_microphone_off)
{
	WRITE(1, OUVER_MODE, 5, 0x80, OUVER_MIC_DETECT, 1);
	zassert_true(fake.mic);
	ctrl_disconnected();
	zassert_false(fake.mic, "the microphone stops with the link");
	zassert_false(fake.active);
	ctrl_connected(244);
	zassert_equal(ctrl_mic_mode(), OUVER_MIC_OFF);
	zassert_false(ctrl_keep_display_on());
}

ZTEST(controller, test_events_fit_one_packet_at_the_minimum_mtu)
{
	ctrl_set_packet_size(OUVER_MIN_PACKET);
	WRITE(1, 0x7F, 30, 0x80);
	assert_refused(0x7F, 30, OUVER_UNKNOWN_TYPE);
}

ZTEST(controller, test_only_the_bonded_phone_on_a_secure_link_may_write)
{
	zassert_true(ctrl_write_allowed(4, true), "bonded, LE Secure Connections");
	zassert_false(ctrl_write_allowed(4, false), "an authenticated link that is not the bond");
	zassert_false(ctrl_write_allowed(3, true), "legacy pairing");
	zassert_false(ctrl_write_allowed(2, true), "encrypted without MITM protection");
	zassert_false(ctrl_write_allowed(1, false), "no security at all");
}

ZTEST(controller, test_the_info_packet_describes_this_display)
{
	uint8_t packet[32];
	size_t n = ctrl_info_packet(packet, sizeof(packet));
	const uint8_t want[] = {1, OUVER_INFO, 0, 0x80, OUVER_KIND_DISPLAY, FIRMWARE_MAJOR, FIRMWARE_MINOR,
				FIRMWARE_PATCH, 21, 4, 128, 0, 64, 0, 0x0B};

	zassert_equal(n, sizeof(want));
	zassert_mem_equal(packet, want, sizeof(want));
	zassert_equal(ctrl_info_packet(packet, 10), 0, "too small a buffer gives nothing");
}

ZTEST(controller, test_battery_levels_and_failed_readings)
{
	struct battery_level b = {0};

	zassert_equal(battery_percent_from_mv(4250), 100);
	zassert_equal(battery_percent_from_mv(4200), 100);
	zassert_equal(battery_percent_from_mv(3830), 50);
	zassert_equal(battery_percent_from_mv(3300), 0);
	zassert_equal(battery_percent_from_mv(3000), 0);
	for (int mv = 3000; mv < 4300; mv += 10) {
		zassert_true(battery_percent_from_mv(mv) <= battery_percent_from_mv(mv + 10), "monotonic at %d", mv);
	}

	zassert_false(battery_level_update(&b, -5, 3900), "a failed read is not a level");
	zassert_false(b.known);
	zassert_true(battery_level_update(&b, 0, 3830));
	zassert_equal(b.percent, 50);
	zassert_false(battery_level_update(&b, -5, 0), "a failed read keeps the last level");
	zassert_false(battery_level_update(&b, 0, 100), "an impossible voltage is a fault");
	zassert_false(battery_level_update(&b, 0, 9000));
	zassert_equal(b.percent, 50);
	zassert_false(battery_level_update(&b, 0, 3831), "same level: nothing to notify");
	zassert_true(battery_level_update(&b, 0, 4200));
	zassert_equal(b.percent, 100);
}

ZTEST_SUITE(controller, NULL, setup, before, NULL, NULL);
