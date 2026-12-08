/*
 * Hardware modules of the display firmware. Each one owns its peripheral and does its slow work
 * (I2C, ADC, PDM) on a kernel work item or thread, so callers never wait on the bus.
 */
#ifndef OUVER_HW_H_
#define OUVER_HW_H_

#include <stdbool.h>
#include <stdint.h>

#include "battery.h" /* common/power: battery_init, battery_get */
#include "button.h"  /* common/input: button_init */
#include "screen.h"

/* OLED: draws a framebuffer and turns the panel on, or turns it off (panel sleep). */
int oled_init(void);
void oled_show(const struct screen *scr);
void oled_off(void);

/* Microphone: powered and read only while on; speech start and end go to ctrl_speech(). */
int mic_init(void);
void mic_set_power(bool on);

/* Bluetooth: GATT services, advertising, pairing and the connection interval. */
int ble_init(void);
void ble_link_active(bool active);
int ble_notify_event(const uint8_t *packet, size_t len);
int ble_notify_audio(const uint8_t *packet, size_t len);
void ble_notify_battery(uint8_t percent);
/* Deletes the bond, drops the link and opens the pairing window again. */
void ble_forget_bond(void);

#endif /* OUVER_HW_H_ */
