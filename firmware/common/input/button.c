/*
 * Bond-reset button on D1 (P0.03) to GND. A press starts a 3 s kernel timer; letting go cancels it.
 * When the timer ends the pin is read again, so a bounce at release never counts as a hold.
 */
#include <zephyr/drivers/gpio.h>
#include <zephyr/kernel.h>

#include "button.h"

#define HOLD K_SECONDS(3)

static const struct gpio_dt_spec button = GPIO_DT_SPEC_GET(DT_PATH(zephyr_user), bond_button_gpios);
static struct gpio_callback edge_cb;
static void (*on_held)(void);

static void hold_end(struct k_work *work)
{
	ARG_UNUSED(work);
	if (gpio_pin_get_dt(&button) == 1 && on_held) {
		on_held();
	}
}

static K_WORK_DELAYABLE_DEFINE(hold_work, hold_end);

static void edge(const struct device *dev, struct gpio_callback *cb, uint32_t pins)
{
	ARG_UNUSED(dev);
	ARG_UNUSED(cb);
	ARG_UNUSED(pins);
	if (gpio_pin_get_dt(&button) == 1) {
		k_work_reschedule(&hold_work, HOLD);
	} else {
		k_work_cancel_delayable(&hold_work);
	}
}

int button_init(void (*held)(void))
{
	int err;

	on_held = held;
	if (!gpio_is_ready_dt(&button)) {
		return -ENODEV;
	}
	err = gpio_pin_configure_dt(&button, GPIO_INPUT);
	if (!err) {
		err = gpio_pin_interrupt_configure_dt(&button, GPIO_INT_EDGE_BOTH);
	}
	if (!err) {
		gpio_init_callback(&edge_cb, edge, BIT(button.pin));
		err = gpio_add_callback_dt(&button, &edge_cb);
	}
	return err;
}
