/* What the display does with the phone's messages: see controller.h. */
#include "controller.h"

#include <string.h>
#include <zephyr/kernel.h>

#include "audio_stream.h"

/* Zephyr's BT_SECURITY_L4: encrypted, authenticated, LE Secure Connections. */
#define SECURITY_L4 4

static const struct ctrl_ops *ops;
static struct ouver_reassembler reasm;
static struct screen page_screen;
static size_t packet_size = OUVER_MIN_PACKET;
static uint8_t next_id;
static uint8_t mic_mode;
static bool keep_on;
static bool connected;
static bool audio_active; /* the short interval was asked for audio; cleared when the hold ends */
static K_MUTEX_DEFINE(lock);

static void active_end(struct k_work *work);
static void display_idle(struct k_work *work);
static K_WORK_DELAYABLE_DEFINE(active_work, active_end);
static K_WORK_DELAYABLE_DEFINE(display_work, display_idle);

static void active_end(struct k_work *work)
{
	ARG_UNUSED(work);
	k_mutex_lock(&lock, K_FOREVER);
	audio_active = false;
	k_mutex_unlock(&lock);
	ops->link_active(false);
}

static void display_idle(struct k_work *work)
{
	ARG_UNUSED(work);
	k_mutex_lock(&lock, K_FOREVER);
	bool off = !keep_on;

	k_mutex_unlock(&lock);
	if (off) {
		ops->display_off();
	}
}

/* Sends one device-to-phone message as Events notifications. Called with the lock held. */
static void send_event(const struct ouver_msg *msg)
{
	uint8_t payload[16];
	uint8_t packet[OUVER_HEADER_SIZE + sizeof(payload)];
	int len = ouver_encode(msg, payload, sizeof(payload));

	if (len < 0 || !connected) {
		return;
	}
	/* Events are a few bytes, so they always fit one packet even at the minimum MTU. */
	int n = ouver_fragment(msg->type, next_id++, payload, (size_t)len, packet_size, 0, packet);

	if (n > 0) {
		ops->notify(packet, (size_t)n);
	}
}

static void refuse(uint8_t type, uint8_t id, enum ouver_reason reason)
{
	struct ouver_msg msg = {.type = OUVER_REFUSED, .refused = {.type = type, .id = id, .reason = reason}};

	send_event(&msg);
}

static void schedule_idle(void)
{
	k_work_reschedule(&active_work, K_MSEC(CTRL_ACTIVE_HOLD_MS));
	k_work_reschedule(&display_work, K_MSEC(CTRL_DISPLAY_IDLE_MS));
}

static void set_mic(uint8_t mode)
{
	if (mode != mic_mode) {
		bool was_on = mic_mode != OUVER_MIC_OFF;

		mic_mode = mode;
		if (was_on != (mode != OUVER_MIC_OFF)) {
			ops->mic_power(mode != OUVER_MIC_OFF);
		}
	}
}

void ctrl_init(const struct ctrl_ops *o)
{
	ops = o;
	ouver_reassembler_reset(&reasm);
	mic_mode = OUVER_MIC_OFF;
	keep_on = false;
	connected = false;
}

void ctrl_connected(size_t size)
{
	k_mutex_lock(&lock, K_FOREVER);
	ouver_reassembler_reset(&reasm);
	packet_size = size;
	connected = true;
	audio_active = false;
	keep_on = false;
	set_mic(OUVER_MIC_OFF);
	k_mutex_unlock(&lock);
}

void ctrl_disconnected(void)
{
	k_mutex_lock(&lock, K_FOREVER);
	connected = false;
	audio_active = false;
	ouver_reassembler_reset(&reasm);
	keep_on = false;
	set_mic(OUVER_MIC_OFF);
	k_mutex_unlock(&lock);
	k_work_cancel_delayable(&active_work);
	ops->link_active(false);
	/* What is on screen stays until the idle time, then the display turns off. */
	k_work_reschedule(&display_work, K_MSEC(CTRL_DISPLAY_IDLE_MS));
}

void ctrl_set_packet_size(size_t size)
{
	k_mutex_lock(&lock, K_FOREVER);
	packet_size = size;
	k_mutex_unlock(&lock);
}

static void handle(const struct ouver_step *step)
{
	const struct ouver_msg *msg = &step->msg;

	switch (msg->type) {
	case OUVER_PAGE:
		screen_page(&page_screen, &msg->page);
		ops->show(&page_screen);
		ops->link_active(true);
		schedule_idle();
		break;
	case OUVER_CLEAR:
		screen_clear(&page_screen);
		ops->show(&page_screen);
		if (!keep_on) {
			k_work_cancel_delayable(&display_work);
			ops->display_off();
		}
		break;
	case OUVER_MODE:
		/* A block of 320 samples needs a 244-byte packet; a smaller link cannot stream (reason 6). */
		if (msg->mode.mic == OUVER_MIC_STREAM && packet_size < CTRL_AUDIO_MIN_PACKET) {
			refuse(step->type, step->id, OUVER_NOT_SUPPORTED);
			break;
		}
		keep_on = msg->mode.keep_display_on;
		set_mic(msg->mode.mic);
		if (!keep_on) {
			k_work_reschedule(&display_work, K_MSEC(CTRL_DISPLAY_IDLE_MS));
		}
		break;
	default:
		/* A device-to-phone type written to the device: not something it accepts. */
		refuse(step->type, step->id, OUVER_UNKNOWN_TYPE);
		break;
	}
}

void ctrl_control_write(const uint8_t *packet, size_t len)
{
	struct ouver_step step;

	k_mutex_lock(&lock, K_FOREVER);
	ouver_reassembler_accept(&reasm, packet, len, &step);
	if (step.kind == OUVER_STEP_REFUSED) {
		refuse(step.type, step.id, step.reason);
	} else if (step.kind == OUVER_STEP_DONE) {
		handle(&step);
	}
	k_mutex_unlock(&lock);
}

void ctrl_speech(bool started)
{
	k_mutex_lock(&lock, K_FOREVER);
	if (mic_mode == OUVER_MIC_DETECT) {
		struct ouver_msg msg = {.type = OUVER_SPEECH, .speech_started = started};

		send_event(&msg);
	}
	k_mutex_unlock(&lock);
}

void ctrl_audio(const struct ouver_audio *block)
{
	struct ouver_msg msg = {.type = OUVER_AUDIO, .audio = *block};
	uint8_t payload[OUVER_AUDIO_HEADER + STREAM_CODE_BYTES];
	uint8_t packet[OUVER_HEADER_SIZE + sizeof(payload)];

	k_mutex_lock(&lock, K_FOREVER);
	if (mic_mode != OUVER_MIC_STREAM || !connected || packet_size < CTRL_AUDIO_MIN_PACKET) {
		k_mutex_unlock(&lock);
		return;
	}
	int len = ouver_encode(&msg, payload, sizeof(payload));
	/* AUDIO is always one fragment and carries no message id (docs/protocol.md 6.3). */
	int n = len < 0 ? -1 : ouver_fragment(OUVER_AUDIO, 0, payload, (size_t)len, packet_size, 0, packet);

	if (n > 0) {
		/* Short connection interval while audio flows, back to the long one after the hold. */
		if (!audio_active) {
			audio_active = true;
			ops->link_active(true);
		}
		k_work_reschedule(&active_work, K_MSEC(CTRL_ACTIVE_HOLD_MS));
		/* A block the link cannot take is dropped; the phone sees the sequence gap. */
		(void)ops->notify_audio(packet, (size_t)n);
	}
	k_mutex_unlock(&lock);
}

void ctrl_show_own(const struct screen *scr)
{
	ops->show(scr);
	k_work_reschedule(&display_work, K_MSEC(CTRL_DISPLAY_IDLE_MS));
}

size_t ctrl_info_packet(uint8_t *out, size_t cap)
{
	struct ouver_msg msg = {
		.type = OUVER_INFO,
		.info = {
			.kind = OUVER_KIND_DISPLAY,
			.firmware = {FIRMWARE_MAJOR, FIRMWARE_MINOR, FIRMWARE_PATCH},
			.columns = SCREEN_COLUMNS,
			.rows = SCREEN_ROWS,
			.width = SCREEN_W,
			.height = SCREEN_H,
			.features = DISPLAY_FEATURES,
		},
	};
	uint8_t payload[11];
	int len = ouver_encode(&msg, payload, sizeof(payload));

	if (len < 0 || cap < OUVER_HEADER_SIZE + (size_t)len) {
		return 0;
	}
	int n = ouver_fragment(OUVER_INFO, 0, payload, (size_t)len, OUVER_MIN_PACKET, 0, out);

	return n > 0 ? (size_t)n : 0;
}

bool ctrl_write_allowed(int security_level, bool peer_is_bonded)
{
	return peer_is_bonded && security_level >= SECURITY_L4;
}

uint8_t ctrl_mic_mode(void)
{
	return mic_mode;
}

bool ctrl_keep_display_on(void)
{
	return keep_on;
}
