/*
 * Battery voltage on P0.31 (AIN7) through the board's 1 MOhm / 510 kOhm divider. P0.14 enables the
 * divider when LOW. It is driven LOW once at start and never changed: driven HIGH, the full battery
 * voltage reaches P0.31, above its rating (docs/research.md). The voltage-divider driver is not
 * used because it switches its power pin.
 */
#include <zephyr/device.h>
#include <zephyr/drivers/adc.h>
#include <zephyr/drivers/gpio.h>
#include <zephyr/kernel.h>

#include "battery.h"
#include "battery_level.h"

#define READ_PERIOD K_SECONDS(60)
#define DIVIDER_TOTAL_KOHM 1510
#define DIVIDER_LOW_KOHM 510

static const struct adc_dt_spec channel = ADC_DT_SPEC_GET(DT_PATH(zephyr_user));
static const struct gpio_dt_spec divider_enable =
	GPIO_DT_SPEC_GET(DT_PATH(zephyr_user), battery_enable_gpios);

static struct battery_level level;
static void (*on_change)(uint8_t percent);

static int read_mv(int *mv)
{
	int16_t raw;
	struct adc_sequence seq = {
		.buffer = &raw,
		.buffer_size = sizeof(raw),
	};
	int32_t val;
	int err = adc_sequence_init_dt(&channel, &seq);

	if (!err) {
		err = adc_read_dt(&channel, &seq);
	}
	if (err) {
		return err;
	}
	val = raw;
	err = adc_raw_to_millivolts_dt(&channel, &val);
	*mv = val * DIVIDER_TOTAL_KOHM / DIVIDER_LOW_KOHM;
	return err;
}

static void measure(struct k_work *work)
{
	int mv = 0;
	int err = read_mv(&mv);

	if (battery_level_update(&level, err, mv) && on_change) {
		on_change(level.percent);
	}
	k_work_schedule(k_work_delayable_from_work(work), READ_PERIOD);
}

static K_WORK_DELAYABLE_DEFINE(measure_work, measure);

int battery_init(void (*changed)(uint8_t percent))
{
	int err;

	on_change = changed;
	if (!gpio_is_ready_dt(&divider_enable) || !adc_is_ready_dt(&channel)) {
		return -ENODEV;
	}
	err = gpio_pin_configure_dt(&divider_enable, GPIO_OUTPUT_INACTIVE);
	if (!err) {
		err = adc_channel_setup_dt(&channel);
	}
	if (!err) {
		k_work_schedule(&measure_work, K_NO_WAIT);
	}
	return err;
}

bool battery_get(uint8_t *percent)
{
	*percent = level.percent;
	return level.known;
}
