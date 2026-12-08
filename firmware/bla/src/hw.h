/*
 * Hardware modules of the Bla keyboard firmware. Key reading (keypad scan or CardKB poll) and the
 * Events notifications run on bla_key_q, a thread of their own, so a notification that waits for a
 * Bluetooth buffer never holds up the system work queue.
 */
#ifndef BLA_HW_H_
#define BLA_HW_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <zephyr/kernel.h>

#include "battery.h" /* common/power */
#include "button.h"  /* common/input */
#include "controller.h"

extern struct k_work_q bla_key_q;

/* Keys: the 4x4 keypad (matrix.c) or the CardKB (cardkb.c), chosen at build time. */
int keys_init(void);
/* CardKB supply on or off; the keypad draws nothing while idle, so it ignores this. */
void keys_power(bool on);

/* Onboard RGB LED: short flashes only, so it costs almost nothing. */
enum led_color { LED_RED, LED_GREEN, LED_BLUE };
int led_init(void);
void led_flash(enum led_color color, uint32_t ms);
/* A short flash every 2 s while on: the pairing window is open. */
void led_pairing_blink(bool on);
void led_feedback(enum bla_feedback what);

/* Bluetooth: GATT services, advertising, pairing with a passkey typed on the keyboard. */
int ble_init(void);
int ble_notify_event(const uint8_t *packet, size_t len);
void ble_notify_battery(uint8_t percent);
void ble_passkey_entry(unsigned int passkey);
void ble_passkey_cancel(void);
/* A key with no phone connected: fast advertising again, so the phone reconnects quickly. */
void ble_wake(void);
/* Deletes the bond, drops the link and opens the pairing window again. */
void ble_forget_bond(void);

#endif /* BLA_HW_H_ */
