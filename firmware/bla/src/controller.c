/* What a Bla keyboard does: see controller.h. */
#include "controller.h"

#include <zephyr/kernel.h>

/* Zephyr's BT_SECURITY_L4: encrypted, authenticated, LE Secure Connections. */
#define SECURITY_L4 4

static const struct bla_ops *ops;
static uint8_t kind;
static struct ouver_reassembler reasm;
static size_t packet_size = OUVER_MIN_PACKET;
static uint8_t next_id;
static bool connected;
static bool entering;   /* typing the pairing passkey */
static bool sent;       /* passkey sent or cancelled: keys wait for the end of pairing */
static unsigned int passkey;
static uint8_t digits;
static K_MUTEX_DEFINE(lock);

/*
 * Builds one device-to-phone packet under the lock. The notification goes out after the lock is
 * released, because it may wait for a free Bluetooth buffer. Returns the length, or 0 for none.
 */
static size_t build_event(const struct ouver_msg *msg, uint8_t *packet)
{
	uint8_t payload[8];
	int len = ouver_encode(msg, payload, sizeof(payload));

	if (len < 0 || !connected) {
		return 0;
	}
	/* Events are a few bytes, so they always fit one packet even at the minimum MTU. */
	int n = ouver_fragment(msg->type, next_id++, payload, (size_t)len, packet_size, 0, packet);

	return n > 0 ? (size_t)n : 0;
}

static void send_packet(const uint8_t *packet, size_t n)
{
	if (n > 0) {
		(void)ops->notify(packet, n);
	}
}

void bla_init(const struct bla_ops *o, uint8_t device_kind)
{
	ops = o;
	kind = device_kind;
	k_mutex_lock(&lock, K_FOREVER);
	ouver_reassembler_reset(&reasm);
	connected = false;
	entering = false;
	packet_size = OUVER_MIN_PACKET;
	k_mutex_unlock(&lock);
}

void bla_connected(size_t size)
{
	k_mutex_lock(&lock, K_FOREVER);
	ouver_reassembler_reset(&reasm);
	packet_size = size;
	connected = true;
	k_mutex_unlock(&lock);
	ops->keyboard_power(true);
}

void bla_disconnected(void)
{
	k_mutex_lock(&lock, K_FOREVER);
	connected = false;
	entering = false;
	ouver_reassembler_reset(&reasm);
	k_mutex_unlock(&lock);
	ops->keyboard_power(false);
}

void bla_set_packet_size(size_t size)
{
	k_mutex_lock(&lock, K_FOREVER);
	packet_size = size;
	k_mutex_unlock(&lock);
}

void bla_control_write(const uint8_t *packet, size_t len)
{
	struct ouver_step step;
	uint8_t out[OUVER_HEADER_SIZE + 8];
	size_t n = 0;

	k_mutex_lock(&lock, K_FOREVER);
	ouver_reassembler_accept(&reasm, packet, len, &step);
	enum ouver_reason reason = OUVER_OK;

	if (step.kind == OUVER_STEP_REFUSED) {
		reason = step.reason;
	} else if (step.kind == OUVER_STEP_DONE) {
		switch (step.msg.type) {
		case OUVER_PAGE:
		case OUVER_CLEAR:
			reason = OUVER_NOT_SUPPORTED; /* no display */
			break;
		case OUVER_MODE:
			/* No microphone: only "off" is accepted; there is no display to keep on. */
			reason = step.msg.mode.mic == OUVER_MIC_OFF ? OUVER_OK : OUVER_NOT_SUPPORTED;
			break;
		default:
			/* A device-to-phone type written to the device. */
			reason = OUVER_UNKNOWN_TYPE;
			break;
		}
	}
	if (reason != OUVER_OK) {
		struct ouver_msg msg = {
			.type = OUVER_REFUSED,
			.refused = {.type = step.type, .id = step.id, .reason = reason},
		};
		n = build_event(&msg, out);
	}
	k_mutex_unlock(&lock);
	send_packet(out, n);
}

/* Passkey entry, called with the lock held. Returns the feedback to give, or -1 for none. */
static int passkey_key(uint8_t code, enum key_action action, bool *submit, bool *cancel)
{
	bool t9 = kind == OUVER_KIND_T9;

	if (action != KEY_PRESSED) {
		return -1;
	}
	if (code >= '0' && code <= '9') {
		if (digits >= BLA_PASSKEY_DIGITS) {
			return BLA_FB_REJECTED;
		}
		passkey = passkey * 10u + (code - '0');
		digits++;
		return BLA_FB_DIGIT;
	}
	if (code == (t9 ? 'A' : CARDKB_BACKSPACE)) {
		if (digits == 0) {
			return -1;
		}
		passkey /= 10u;
		digits--;
		return BLA_FB_DIGIT;
	}
	if (code == (t9 ? '#' : CARDKB_ENTER)) {
		if (digits != BLA_PASSKEY_DIGITS) {
			return BLA_FB_REJECTED;
		}
		sent = true;
		*submit = true;
		return -1;
	}
	if (code == (t9 ? 'D' : CARDKB_ESCAPE)) {
		sent = true;
		*cancel = true;
	}
	return -1;
}

void bla_key(uint8_t code, enum key_action action)
{
	uint8_t out[OUVER_HEADER_SIZE + 8];
	size_t n = 0;
	bool submit = false;
	bool cancel = false;
	bool wake = false;
	int feedback = -1;
	unsigned int typed = 0;

	k_mutex_lock(&lock, K_FOREVER);
	if (entering) {
		/* After the passkey went out, the confirm key's release and anything else typed before
		 * pairing ends must not reach the phone as keys. */
		if (!sent) {
			feedback = passkey_key(code, action, &submit, &cancel);
			typed = passkey;
		}
	} else if (connected) {
		struct ouver_msg msg = {
			.type = OUVER_KEY,
			.key = {
				.source = kind == OUVER_KIND_T9 ? 0 : 1,
				.code = code,
				.action = (uint8_t)action,
			},
		};
		n = build_event(&msg, out);
	} else {
		wake = action == KEY_PRESSED;
	}
	k_mutex_unlock(&lock);

	/* Calls into the Bluetooth stack and the LED run without the lock. */
	if (feedback >= 0) {
		ops->feedback((enum bla_feedback)feedback);
	}
	if (submit) {
		ops->passkey_entry(typed);
	} else if (cancel) {
		ops->passkey_cancel();
	}
	if (wake) {
		ops->wake();
	}
	send_packet(out, n);
}

void bla_passkey_requested(void)
{
	k_mutex_lock(&lock, K_FOREVER);
	entering = true;
	sent = false;
	passkey = 0;
	digits = 0;
	k_mutex_unlock(&lock);
}

void bla_pairing_ended(void)
{
	k_mutex_lock(&lock, K_FOREVER);
	entering = false;
	k_mutex_unlock(&lock);
}

size_t bla_info_packet(uint8_t *out, size_t cap)
{
	struct ouver_msg msg = {
		.type = OUVER_INFO,
		.info = {
			.kind = kind,
			.firmware = {FIRMWARE_MAJOR, FIRMWARE_MINOR, FIRMWARE_PATCH},
			/* No display: no columns, rows or pixels. */
			.features = BLA_FEATURES,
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

bool bla_write_allowed(int security_level, bool peer_is_bonded)
{
	return peer_is_bonded && security_level >= SECURITY_L4;
}

bool bla_in_passkey_entry(void)
{
	return entering;
}
