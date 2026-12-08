/*
 * What a Bla keyboard does, with no Bluetooth or hardware calls: those come in through struct
 * bla_ops, so the native_sim tests drive the same code with fakes. A keyboard sends keys only,
 * never text (docs/protocol.md 6.2): the app does the predictive text.
 *
 * While Android asks for the pairing passkey, keys type the passkey instead (protocol section 3):
 * digits, then `#` (T9) or Enter (CardKB). `A` or Backspace deletes a digit; `D` or Escape cancels.
 */
#ifndef BLA_CONTROLLER_H_
#define BLA_CONTROLLER_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "keyscan.h"
#include "ouver_protocol.h"

#define FIRMWARE_MAJOR 0
#define FIRMWARE_MINOR 7
#define FIRMWARE_PATCH 0
#define BLA_FEATURES OUVER_FEATURE_KEYS

#define BLA_PASSKEY_DIGITS 6

/* CardKB bytes with a meaning in passkey entry (the app uses the same ones, Composer.kt). */
#define CARDKB_BACKSPACE 0x08
#define CARDKB_ENTER 0x0D
#define CARDKB_ESCAPE 0x1B

enum bla_feedback {
	BLA_FB_DIGIT,    /* a passkey digit was taken or deleted */
	BLA_FB_REJECTED, /* confirm pressed before six digits */
};

struct bla_ops {
	int (*notify)(const uint8_t *packet, size_t len); /* one Events notification; may wait for a buffer */
	void (*passkey_entry)(unsigned int passkey);     /* the typed passkey, to the Bluetooth stack */
	void (*passkey_cancel)(void);
	void (*keyboard_power)(bool on); /* CardKB supply; the keypad needs none */
	void (*wake)(void);              /* a key with no phone connected: advertise fast */
	void (*feedback)(enum bla_feedback what);
};

/* [kind] is OUVER_KIND_T9 or OUVER_KIND_CARDKB. */
void bla_init(const struct bla_ops *ops, uint8_t kind);

/* A phone connected: the keyboard is powered (CardKB) and keys go to it once it subscribes. */
void bla_connected(size_t packet_size);
/* The link dropped: an unfinished message and passkey entry are dropped, the CardKB is switched off. */
void bla_disconnected(void);
void bla_set_packet_size(size_t packet_size);

/* One packet written to the Control characteristic by the bonded phone. */
void bla_control_write(const uint8_t *packet, size_t len);

/* One key event from the keypad scan or the CardKB poll. */
void bla_key(uint8_t code, enum key_action action);

/*
 * Android asks for the passkey: the next keys type it. Once it is sent (or cancelled), keys go
 * nowhere until bla_pairing_ended(), so the confirm key's release never reaches the phone.
 */
void bla_passkey_requested(void);
/* Pairing finished, failed or was cancelled: keys are keys again. */
void bla_pairing_ended(void);

/* The INFO packet (docs/protocol.md 6.4). Returns its length. */
size_t bla_info_packet(uint8_t *out, size_t cap);

/* Whether a Control write is accepted: only from the bonded phone on an LE Secure Connections link. */
bool bla_write_allowed(int security_level, bool peer_is_bonded);

/* Test view of the state. */
bool bla_in_passkey_entry(void);

#endif /* BLA_CONTROLLER_H_ */
