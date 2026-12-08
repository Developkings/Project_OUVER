/*
 * Battery measurement shared by every Ouver board on the XIAO nRF52840 (display and Bla keyboards).
 * The board overlay gives `zephyr,user` the ADC channel (io-channels) and battery-enable-gpios.
 */
#ifndef OUVER_BATTERY_H_
#define OUVER_BATTERY_H_

#include <stdbool.h>
#include <stdint.h>

/* Battery: measured every minute; [changed] runs with the new percent when it changes. */
int battery_init(void (*changed)(uint8_t percent));
/* The last good level, or false before the first good reading. */
bool battery_get(uint8_t *percent);

#endif /* OUVER_BATTERY_H_ */
