/*
 * 4x4 matrix keypad: debouncing, ghost rejection and the held and repeat timing of docs/protocol.md
 * section 6.2. Plain C with no Zephyr calls, so the native_sim tests feed it made-up scans with
 * made-up times. matrix.c reads the pins and calls keyscan_step() every KEYSCAN_PERIOD_MS.
 */
#ifndef BLA_KEYSCAN_H_
#define BLA_KEYSCAN_H_

#include <stdbool.h>
#include <stdint.h>

#define KEYSCAN_ROWS 4
#define KEYSCAN_COLS 4
#define KEYSCAN_KEYS (KEYSCAN_ROWS * KEYSCAN_COLS)

/* A raw scan has bit (row * KEYSCAN_COLS + col) set for each closed contact. */
#define KEYSCAN_BIT(row, col) ((uint16_t)1u << ((row) * KEYSCAN_COLS + (col)))

#define KEYSCAN_PERIOD_MS 5
/* A new state counts once it was read the same for this long (contact bounce is under 10 ms). */
#define KEYSCAN_DEBOUNCE_MS 15
/* A key down this long is "held" (protocol 6.2), then repeats at this period while it stays down. */
#define KEYSCAN_HELD_MS 600
#define KEYSCAN_REPEAT_MS 150

/* Key actions, as on the wire (docs/protocol.md 6.2). */
enum key_action { KEY_RELEASED = 0, KEY_PRESSED = 1, KEY_HELD = 2, KEY_REPEAT = 3 };

/* The printed legend of a standard 4x4 membrane keypad, row by row: index = row * 4 + col. */
extern const char keyscan_legend[KEYSCAN_KEYS];

/* Receives one key event: [code] is the key's legend character. */
typedef void (*keyscan_emit_fn)(void *ctx, uint8_t code, enum key_action action);

struct keyscan {
	uint16_t stable;    /* debounced keys that are down */
	uint16_t candidate; /* the last raw scan */
	uint32_t candidate_since;
	uint16_t held;      /* keys already reported as held */
	uint32_t down_since[KEYSCAN_KEYS];
	uint32_t next_repeat[KEYSCAN_KEYS];
};

void keyscan_reset(struct keyscan *ks);

/*
 * Takes one raw scan read at [now_ms] (a free-running millisecond clock that may wrap) and emits
 * the events it causes: releases first, then presses, then held and repeat, each in key order.
 * A keypad without diodes shows a fourth, ghost key when three keys form three corners of a
 * rectangle, so a scan with all four corners closed is ambiguous and is not taken until it changes.
 * Returns true while scanning must go on (a key is down or the state is still settling); false
 * when every key is up and settled, so the caller can go back to waiting for a key interrupt.
 */
bool keyscan_step(struct keyscan *ks, uint16_t raw, uint32_t now_ms, keyscan_emit_fn emit, void *ctx);

/* True when two rows of [keys] share two or more closed columns: four corners, one may be a ghost. */
bool keyscan_ambiguous(uint16_t keys);

#endif /* BLA_KEYSCAN_H_ */
