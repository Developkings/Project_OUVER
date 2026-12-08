/*
 * What the display does with the phone's messages, with no Bluetooth or hardware calls: those
 * come in through struct ctrl_ops, so the native_sim tests drive the same code with fakes.
 * All timing runs on kernel delayable work items, never busy-waits.
 */
#ifndef OUVER_CONTROLLER_H_
#define OUVER_CONTROLLER_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "ouver_protocol.h"
#include "screen.h"

#define FIRMWARE_MAJOR 0
#define FIRMWARE_MINOR 6
#define FIRMWARE_PATCH 0
#define DISPLAY_FEATURES (OUVER_FEATURE_DISPLAY | OUVER_FEATURE_MICROPHONE | OUVER_FEATURE_AUDIO_STREAM)

/* After this long without a page the link goes back to the long, low-power interval. */
#define CTRL_ACTIVE_HOLD_MS 5000
/* After this long without a page the display turns off, unless MODE keeps it on. */
#define CTRL_DISPLAY_IDLE_MS 20000

struct ctrl_ops {
	void (*show)(const struct screen *scr); /* draw the framebuffer and turn the display on */
	void (*display_off)(void);
	void (*link_active)(bool active); /* true: short connection interval */
	void (*mic_power)(bool on);       /* microphone and speech detection */
	int (*notify)(const uint8_t *packet, size_t len); /* one Events notification */
	int (*notify_audio)(const uint8_t *packet, size_t len); /* one Audio notification; may drop it */
};

/* Streaming needs packets of 244 bytes, an ATT MTU of 247 (docs/protocol.md 5.3). */
#define CTRL_AUDIO_MIN_PACKET 244

void ctrl_init(const struct ctrl_ops *ops);

/* A phone connected: MODE starts as mic 0, flags 0 (docs/protocol.md 5.3). */
void ctrl_connected(size_t packet_size);
/* The link dropped: an unfinished message is dropped, the microphone and link activity stop. */
void ctrl_disconnected(void);
/* The ATT MTU changed: packets are at most MTU - 3 bytes. */
void ctrl_set_packet_size(size_t packet_size);

/* One packet written to the Control characteristic by the bonded phone. */
void ctrl_control_write(const uint8_t *packet, size_t len);

/* The speech detector's start (true) or end (false). Sent only while MODE mic is detect. */
void ctrl_speech(bool started);

/*
 * One block of the audio stream (audio_stream.h). Sent as an AUDIO notification only while MODE mic
 * is stream; in every other mode it goes nowhere, so the board sends no audio unless asked.
 */
void ctrl_audio(const struct ouver_audio *block);

/* Shows a screen of the device's own (pairing code, status) and keeps it up until the idle time. */
void ctrl_show_own(const struct screen *scr);

/* The INFO packet (docs/protocol.md 6.4). Returns its length. */
size_t ctrl_info_packet(uint8_t *out, size_t cap);

/*
 * Whether a Control write is accepted: only on an encrypted, authenticated (LE Secure Connections)
 * link with the bonded phone. [security_level] is Zephyr's bt_security_t value.
 */
bool ctrl_write_allowed(int security_level, bool peer_is_bonded);

/* Test view of the state. */
uint8_t ctrl_mic_mode(void);
bool ctrl_keep_display_on(void);

#endif /* OUVER_CONTROLLER_H_ */
