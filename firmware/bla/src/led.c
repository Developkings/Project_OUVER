/*
 * The XIAO's onboard RGB LED (active LOW). A keyboard has no screen, so the LED says what pairing
 * is doing: a short blue flash every 2 s while the pairing window is open, a blue blink for each
 * passkey digit, green when paired, red when pairing failed or the bond was cleared.
 * Flashes are a few milliseconds long, so the LED adds almost nothing to the battery drain.
 */
#include <zephyr/drivers/gpio.h>
#include <zephyr/kernel.h>

#include "hw.h"

#define BLINK_PERIOD K_SECONDS(2)
#define BLINK_MS 20
#define DIGIT_MS 40
#define REJECTED_MS 300

static const struct gpio_dt_spec leds[] = {
	[LED_RED] = GPIO_DT_SPEC_GET(DT_ALIAS(led0), gpios),
	[LED_GREEN] = GPIO_DT_SPEC_GET(DT_ALIAS(led1), gpios),
	[LED_BLUE] = GPIO_DT_SPEC_GET(DT_ALIAS(led2), gpios),
};

static bool blinking;

static void all_off(struct k_work *work)
{
	ARG_UNUSED(work);
	for (size_t i = 0; i < ARRAY_SIZE(leds); i++) {
		gpio_pin_set_dt(&leds[i], 0);
	}
}

static K_WORK_DELAYABLE_DEFINE(off_work, all_off);

void led_flash(enum led_color color, uint32_t ms)
{
	all_off(NULL);
	gpio_pin_set_dt(&leds[color], 1);
	k_work_reschedule(&off_work, K_MSEC(ms));
}

static void blink(struct k_work *work)
{
	if (blinking) {
		led_flash(LED_BLUE, BLINK_MS);
		k_work_reschedule(k_work_delayable_from_work(work), BLINK_PERIOD);
	}
}

static K_WORK_DELAYABLE_DEFINE(blink_work, blink);

void led_pairing_blink(bool on)
{
	blinking = on;
	if (on) {
		k_work_reschedule(&blink_work, K_NO_WAIT);
	} else {
		k_work_cancel_delayable(&blink_work);
	}
}

void led_feedback(enum bla_feedback what)
{
	if (what == BLA_FB_DIGIT) {
		led_flash(LED_BLUE, DIGIT_MS);
	} else {
		led_flash(LED_RED, REJECTED_MS);
	}
}

int led_init(void)
{
	for (size_t i = 0; i < ARRAY_SIZE(leds); i++) {
		if (!gpio_is_ready_dt(&leds[i])) {
			return -ENODEV;
		}
		int err = gpio_pin_configure_dt(&leds[i], GPIO_OUTPUT_INACTIVE);

		if (err) {
			return err;
		}
	}
	return 0;
}
