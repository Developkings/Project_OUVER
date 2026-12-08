/*
 * M5Stack CardKB on the board's I2C (D4 SDA, D5 SCL; docs/build/bla-wiring.md). Its supply goes
 * through a P-channel MOSFET switched by D2: the keyboard is powered only while a phone is
 * connected, since keys typed with no phone would go nowhere. While it is off, the I2C peripheral
 * is suspended and its pins are disconnected inputs, so nothing feeds the unpowered keyboard.
 * Every step runs on bla_key_q; the plan (when to read, when to power-cycle) is cardkb_poll.c.
 */
#include <zephyr/drivers/gpio.h>
#include <zephyr/drivers/i2c.h>
#include <zephyr/kernel.h>
#include <zephyr/pm/device.h>
#include <zephyr/sys/atomic.h>

#include "cardkb_poll.h"
#include "hw.h"

static const struct device *const bus = DEVICE_DT_GET(DT_NODELABEL(i2c1));
static const struct gpio_dt_spec supply = GPIO_DT_SPEC_GET(DT_PATH(zephyr_user), cardkb_power_gpios);

static struct cardkb_poll cp;
static atomic_t wanted;
static bool powered;

static void poll(struct k_work *work);
static void apply_power(struct k_work *work);
static K_WORK_DELAYABLE_DEFINE(poll_work, poll);
static K_WORK_DEFINE(power_work, apply_power);

static void set_supply(bool on)
{
	if (on == powered) {
		return;
	}
	powered = on;
	if (on) {
		gpio_pin_set_dt(&supply, 1);
		pm_device_action_run(bus, PM_DEVICE_ACTION_RESUME);
	} else {
		pm_device_action_run(bus, PM_DEVICE_ACTION_SUSPEND);
		gpio_pin_set_dt(&supply, 0);
	}
}

static void follow(struct cardkb_plan plan)
{
	if (plan.what == CARDKB_POWER_CYCLE) {
		set_supply(false);
	}
	k_work_reschedule_for_queue(&bla_key_q, &poll_work, K_MSEC(plan.delay_ms));
}

static void key(void *ctx, uint8_t code)
{
	ARG_UNUSED(ctx);
	/* The CardKB reports presses only (protocol 6.2: its byte, unchanged). */
	bla_key(code, KEY_PRESSED);
}

static void poll(struct k_work *work)
{
	ARG_UNUSED(work);
	if (!atomic_get(&wanted)) {
		return;
	}
	if (!powered) {
		/* The off time of a power cycle is over. */
		set_supply(true);
		follow(cardkb_poll_powered(&cp));
		return;
	}
	uint8_t byte = 0;
	int err = i2c_read(bus, &byte, 1, CARDKB_ADDR);

	follow(cardkb_poll_result(&cp, err, byte, k_uptime_get_32(), key, NULL));
}

static void apply_power(struct k_work *work)
{
	ARG_UNUSED(work);
	if (atomic_get(&wanted)) {
		if (!powered) {
			set_supply(true);
			follow(cardkb_poll_powered(&cp));
		}
	} else {
		k_work_cancel_delayable(&poll_work);
		set_supply(false);
	}
}

void keys_power(bool on)
{
	atomic_set(&wanted, on);
	k_work_submit_to_queue(&bla_key_q, &power_work);
}

int keys_init(void)
{
	if (!device_is_ready(bus) || !gpio_is_ready_dt(&supply)) {
		return -ENODEV;
	}
	int err = gpio_pin_configure_dt(&supply, GPIO_OUTPUT_INACTIVE);

	if (!err) {
		/* Off until a phone connects. */
		powered = true;
		set_supply(false);
	}
	return err;
}
