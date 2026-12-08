/*
 * Ouver display firmware (docs/plan.md M05). Start-up only: power down what the display never
 * uses, wire the controller to the hardware modules, then main returns and everything runs on
 * kernel threads, work items and interrupts.
 */
#include <zephyr/device.h>
#include <zephyr/kernel.h>
#include <zephyr/pm/device.h>

#include "controller.h"
#include "hw.h"

/*
 * The 2 MB QSPI flash is not used (bonds live in the internal flash). Suspending it sends the
 * deep power-down command. The IMU's supply is never switched on (board overlay).
 */
static void power_down_unused(void)
{
	const struct device *qspi = DEVICE_DT_GET(DT_NODELABEL(p25q16h));

	if (device_is_ready(qspi)) {
		pm_device_action_run(qspi, PM_DEVICE_ACTION_SUSPEND);
	}
}

static const struct ctrl_ops ops = {
	.show = oled_show,
	.display_off = oled_off,
	.link_active = ble_link_active,
	.mic_power = mic_set_power,
	.notify = ble_notify_event,
	.notify_audio = ble_notify_audio,
};

int main(void)
{
	power_down_unused();
	ctrl_init(&ops);
	/*
	 * A missing panel or microphone must not stop the rest: the phone still sees the device and
	 * INFO, and the user can still pair. Each module reports its error by doing nothing.
	 */
	(void)oled_init();
	(void)mic_init();
	(void)battery_init(ble_notify_battery);
	(void)button_init(ble_forget_bond);
	return ble_init();
}
