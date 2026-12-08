/*
 * M5Stack CardKB polling plan: when to read next, which bytes are keys, and when to switch the
 * keyboard's power off and on again because it stopped answering. Plain C with no Zephyr calls, so
 * the native_sim tests drive it with made-up read results. cardkb.c does the I2C reads and switches
 * the power.
 *
 * The CardKB (I2C address 0x5F) answers a one-byte read with the last key pressed, once, and 0
 * when no key was pressed since the last read. It reports no releases.
 */
#ifndef BLA_CARDKB_POLL_H_
#define BLA_CARDKB_POLL_H_

#include <stdbool.h>
#include <stdint.h>

#define CARDKB_ADDR 0x5F

/* After power on, the keyboard's microcontroller needs time to start before it answers. */
#define CARDKB_BOOT_MS 300
/* Fast polling for a while after a key, so quick typing loses nothing; slower when idle. */
#define CARDKB_FAST_MS 20
#define CARDKB_FAST_FOR_MS 5000
#define CARDKB_IDLE_MS 100
/* This many failed reads in a row: the keyboard is switched off and on again. */
#define CARDKB_MAX_ERRORS 10
#define CARDKB_OFF_MS 100
/* After this many power cycles with no answer (keyboard unplugged), poll only this often. */
#define CARDKB_MAX_CYCLES 3
#define CARDKB_ABSENT_MS 1000

enum cardkb_do {
	CARDKB_READ,        /* read again after delay_ms */
	CARDKB_POWER_CYCLE, /* switch off for CARDKB_OFF_MS, then on, then call cardkb_poll_powered() */
};

struct cardkb_plan {
	enum cardkb_do what;
	uint32_t delay_ms;
};

struct cardkb_poll {
	uint32_t last_key_at;
	bool any_key;
	uint8_t errors; /* failed reads in a row */
	uint8_t cycles; /* power cycles in a row with no good read */
};

/* Receives one key: [code] is the byte the CardKB reported, unchanged (docs/protocol.md 6.2). */
typedef void (*cardkb_key_fn)(void *ctx, uint8_t code);

/* The keyboard was just switched on (first time: after a reset of [cp]). Returns the first read. */
struct cardkb_plan cardkb_poll_powered(struct cardkb_poll *cp);

/*
 * One read finished at [now_ms]: [err] is the I2C result (0 for success) and [byte] what was read.
 * Emits the key, if any, and returns what to do next.
 */
struct cardkb_plan cardkb_poll_result(struct cardkb_poll *cp, int err, uint8_t byte, uint32_t now_ms,
				      cardkb_key_fn key, void *ctx);

#endif /* BLA_CARDKB_POLL_H_ */
