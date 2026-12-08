/*
 * Ouver Bla keyboard firmware (docs/plan.md M07b): a 4x4 keypad or an M5Stack CardKB on the plain
 * XIAO nRF52840, chosen at build time (firmware/bla/CMakeLists.txt). Start-up only: power down what
 * the keyboard never uses, start the key thread, wire the controller to the hardware modules, then
 * main returns and everything runs on threads, work items and interrupts.
 */
#include <zephyr/device.h>
#include <zephyr/kernel.h>
#include <zephyr/pm/device.h>

#include "hw.h"

#define KEY_STACK 1536
#define KEY_PRIORITY 5

K_THREAD_STACK_DEFINE(key_stack, KEY_STACK);
struct k_work_q bla_key_q;

/* The 2 MB QSPI flash is not used (bonds live in the internal flash): deep power-down. */
static void power_down_unused(void)
{
	const struct device *qspi = DEVICE_DT_GET(DT_NODELABEL(p25q16h));

	if (device_is_ready(qspi)) {
		pm_device_action_run(qspi, PM_DEVICE_ACTION_SUSPEND);
	}
}

static const struct bla_ops ops = {
	.notify = ble_notify_event,
	.passkey_entry = ble_passkey_entry,
	.passkey_cancel = ble_passkey_cancel,
	.keyboard_power = keys_power,
	.wake = ble_wake,
	.feedback = led_feedback,
};

int main(void)
{
	power_down_unused();
	k_work_queue_start(&bla_key_q, key_stack, K_THREAD_STACK_SIZEOF(key_stack), KEY_PRIORITY, NULL);
	bla_init(&ops, IS_ENABLED(CONFIG_BLA_CARDKB) ? OUVER_KIND_CARDKB : OUVER_KIND_T9);
	/*
	 * A missing keyboard or LED must not stop the rest: the phone still sees the device and INFO,
	 * and the bond can still be cleared. Each module reports its error by doing nothing.
	 */
	(void)led_init();
	(void)keys_init();
	(void)battery_init(ble_notify_battery);
	(void)button_init(ble_forget_bond);
	return ble_init();
}
