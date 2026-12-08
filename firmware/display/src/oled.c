/*
 * The SH1106/SSD1306 panel. Callers (Bluetooth receive thread, controller work items) only copy the
 * framebuffer and queue one work item; the I2C transfer runs on the system work queue. One work
 * item and one "wanted" state keep show and off in order: the last request wins.
 */
#include <string.h>

#include <zephyr/device.h>
#include <zephyr/drivers/display.h>
#include <zephyr/kernel.h>

#include "hw.h"

static const struct device *const panel = DEVICE_DT_GET(DT_CHOSEN(zephyr_display));

static K_MUTEX_DEFINE(lock);
static uint8_t pending[SCREEN_FB_SIZE];
static bool want_on;
static bool is_on;

static void apply(struct k_work *work)
{
	static uint8_t drawing[SCREEN_FB_SIZE];
	bool on;

	ARG_UNUSED(work);
	k_mutex_lock(&lock, K_FOREVER);
	on = want_on;
	if (on) {
		memcpy(drawing, pending, sizeof(drawing));
	}
	k_mutex_unlock(&lock);

	if (on) {
		const struct display_buffer_descriptor desc = {
			.buf_size = sizeof(drawing),
			.width = SCREEN_W,
			.height = SCREEN_H,
			.pitch = SCREEN_W,
		};

		/* A failed write leaves the panel as it was; the next page draws again. */
		if (display_write(panel, 0, 0, &desc, drawing) == 0 && !is_on) {
			is_on = display_blanking_off(panel) == 0;
		}
	} else if (is_on) {
		/* Blanking on puts the controller in sleep mode: the panel draws almost nothing. */
		is_on = display_blanking_on(panel) != 0;
	}
}

static K_WORK_DEFINE(apply_work, apply);

int oled_init(void)
{
	if (!device_is_ready(panel)) {
		return -ENODEV;
	}
	/* The driver leaves the panel on after init; it stays dark until the first screen. */
	is_on = true;
	k_work_submit(&apply_work);
	return 0;
}

void oled_show(const struct screen *scr)
{
	k_mutex_lock(&lock, K_FOREVER);
	memcpy(pending, scr->fb, sizeof(pending));
	want_on = true;
	k_mutex_unlock(&lock);
	k_work_submit(&apply_work);
}

void oled_off(void)
{
	k_mutex_lock(&lock, K_FOREVER);
	want_on = false;
	k_mutex_unlock(&lock);
	k_work_submit(&apply_work);
}
