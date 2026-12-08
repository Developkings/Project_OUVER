/*
 * 4x4 membrane keypad (docs/build/bla-wiring.md). Waiting for a key costs nothing: all four
 * columns are driven LOW and the four rows wait with pull-ups and a level interrupt (the GPIO
 * SENSE wake-up, no running clock). A press pulls a row LOW, which wakes the chip and starts a
 * scan every KEYSCAN_PERIOD_MS on bla_key_q. Each scan drives one column LOW at a time (the others
 * open) and reads the rows. Once every key is up and settled, the columns go LOW again and the
 * interrupt is armed.
 */
#include <zephyr/drivers/gpio.h>
#include <zephyr/kernel.h>

#include "hw.h"
#include "keyscan.h"

#define USER DT_PATH(zephyr_user)

static const struct gpio_dt_spec rows[KEYSCAN_ROWS] = {
	GPIO_DT_SPEC_GET_BY_IDX(USER, row_gpios, 0),
	GPIO_DT_SPEC_GET_BY_IDX(USER, row_gpios, 1),
	GPIO_DT_SPEC_GET_BY_IDX(USER, row_gpios, 2),
	GPIO_DT_SPEC_GET_BY_IDX(USER, row_gpios, 3),
};

static const struct gpio_dt_spec cols[KEYSCAN_COLS] = {
	GPIO_DT_SPEC_GET_BY_IDX(USER, col_gpios, 0),
	GPIO_DT_SPEC_GET_BY_IDX(USER, col_gpios, 1),
	GPIO_DT_SPEC_GET_BY_IDX(USER, col_gpios, 2),
	GPIO_DT_SPEC_GET_BY_IDX(USER, col_gpios, 3),
};

/* Time for a row to follow its column through the pull-up and the keypad's traces. */
#define SETTLE_US 10

static struct gpio_callback row_cb[KEYSCAN_ROWS];
static struct keyscan ks;

static void scan(struct k_work *work);
static K_WORK_DELAYABLE_DEFINE(scan_work, scan);

static void rows_interrupt(gpio_flags_t flags)
{
	for (int r = 0; r < KEYSCAN_ROWS; r++) {
		gpio_pin_interrupt_configure_dt(&rows[r], flags);
	}
}

static void set_columns(int value)
{
	for (int c = 0; c < KEYSCAN_COLS; c++) {
		gpio_pin_set_dt(&cols[c], value);
	}
}

/* Columns LOW, rows armed: the next press wakes the chip. A row already LOW fires at once. */
static void wait_for_key(void)
{
	set_columns(1);
	rows_interrupt(GPIO_INT_LEVEL_ACTIVE);
}

static void row_woke(const struct device *dev, struct gpio_callback *cb, uint32_t pins)
{
	ARG_UNUSED(dev);
	ARG_UNUSED(cb);
	ARG_UNUSED(pins);
	/* A level interrupt fires while the row stays LOW: switch it off until the scan ends. */
	rows_interrupt(GPIO_INT_DISABLE);
	k_work_reschedule_for_queue(&bla_key_q, &scan_work, K_NO_WAIT);
}

static uint16_t read_matrix(void)
{
	uint16_t raw = 0;

	set_columns(0);
	for (int c = 0; c < KEYSCAN_COLS; c++) {
		gpio_pin_set_dt(&cols[c], 1);
		k_busy_wait(SETTLE_US);
		for (int r = 0; r < KEYSCAN_ROWS; r++) {
			if (gpio_pin_get_dt(&rows[r]) == 1) {
				raw |= KEYSCAN_BIT(r, c);
			}
		}
		gpio_pin_set_dt(&cols[c], 0);
	}
	return raw;
}

static void emit(void *ctx, uint8_t code, enum key_action action)
{
	ARG_UNUSED(ctx);
	bla_key(code, action);
}

static void scan(struct k_work *work)
{
	uint16_t raw = read_matrix();

	if (keyscan_step(&ks, raw, k_uptime_get_32(), emit, NULL)) {
		k_work_reschedule_for_queue(&bla_key_q, k_work_delayable_from_work(work),
					    K_MSEC(KEYSCAN_PERIOD_MS));
	} else {
		wait_for_key();
	}
}

int keys_init(void)
{
	int err = 0;

	keyscan_reset(&ks);
	for (int c = 0; c < KEYSCAN_COLS && !err; c++) {
		/* Open drain: "inactive" leaves the column floating, so two pressed keys never short
		 * a driven-HIGH column against a driven-LOW one. */
		err = gpio_is_ready_dt(&cols[c]) ? gpio_pin_configure_dt(&cols[c], GPIO_OUTPUT_ACTIVE |
									   GPIO_OPEN_DRAIN)
						 : -ENODEV;
	}
	for (int r = 0; r < KEYSCAN_ROWS && !err; r++) {
		err = gpio_is_ready_dt(&rows[r]) ? gpio_pin_configure_dt(&rows[r], GPIO_INPUT) : -ENODEV;
		if (!err) {
			gpio_init_callback(&row_cb[r], row_woke, BIT(rows[r].pin));
			err = gpio_add_callback_dt(&rows[r], &row_cb[r]);
		}
	}
	if (!err) {
		wait_for_key();
	}
	return err;
}

void keys_power(bool on)
{
	/* An idle keypad draws no current: nothing to switch. */
	ARG_UNUSED(on);
}
