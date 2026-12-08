# Ouver display: wiring and flashing (M05)

The display is a Seeed XIAO nRF52840 Sense, a 1.3 inch 128×64 I2C OLED, a push button and a single-cell LiPo. The printed holder comes in M10.

## Parts

| Part | Notes |
|---|---|
| Seeed XIAO nRF52840 **Sense** | The Sense version has the microphone the speech detection needs. |
| 1.3 inch OLED, 128×64, I2C, 4 pins (GND, VCC, SCL, SDA) | Most 1.3 inch modules use the SH1106 controller, the firmware's default. A module with an SSD1306 needs the other build line below. The I2C address must be 0x3C (the usual default). |
| Push button, normally open | Deletes the pairing when held for 3 seconds. |
| LiPo cell, 3.7 V, with a JST lead | Soldered to the BAT+ and BAT− pads under the board. The board charges it over USB-C. |

## Connections

| XIAO pin | nRF52840 pin | Goes to |
|---|---|---|
| 3V3 | | OLED VCC |
| GND | | OLED GND, and one leg of the button |
| D4 | P0.04 | OLED SDA |
| D5 | P0.05 | OLED SCL |
| D1 | P0.03 | The other leg of the button (the firmware turns on the pin's internal pull-up, so no resistor is needed) |
| BAT+ / BAT− pads | | The LiPo cell. Check the polarity before soldering: a reversed cell destroys the charger. |

Most OLED modules already carry pull-up resistors on SDA and SCL. Do not add more.

The firmware never uses these pins, and they must stay free: P0.14 (it enables the battery measurement and is held LOW; HIGH can damage P0.31), P0.31 (battery voltage), P0.13 (charge current).

## Build

In WSL (Ubuntu 24.04), once: `sudo bash firmware/tools/setup-zephyr-wsl.sh` installs Zephyr v4.5.0 and its SDK into `/opt` (about 5 GB).

```sh
. /opt/zephyr-ws/.venv/bin/activate
export ZEPHYR_BASE=/opt/zephyr-ws/zephyr
cd /opt/zephyr-ws
west build -b xiao_ble/nrf52840/sense -d ~/build/display <path to Ouver>/firmware/display
```

For an SSD1306 module, add `-- -DEXTRA_DTC_OVERLAY_FILE=ssd1306.overlay` to the build line.

The unit tests run on the PC: `west twister -T <path to Ouver>/firmware/tests -p native_sim`.

## Flash

1. Connect the XIAO by USB-C and double-tap its reset button. A USB drive of the UF2 bootloader appears.
2. Copy `~/build/display/zephyr/zephyr.uf2` to that drive. The board restarts with the new firmware.

## First start and pairing

1. The display shows "Ready to pair" for 2 minutes after it starts.
2. Add the display in the Ouver app. The display shows a 6-digit code; type it into Android's pairing dialog.
3. The display shows "Paired" and then turns off until the phone sends text.

To move the display to another phone, hold the button for 3 seconds. The display shows "Pairing removed", then "Ready to pair", and the pairing window is open again for 2 minutes. A display that already has a phone refuses every other phone.

## Power

- The display turns off 20 seconds after the last page, unless the app's mode keeps it on.
- The Bluetooth link uses a 1 s interval when idle and 30 to 50 ms for 5 seconds after each page.
- The microphone is powered only while the app asks for speech detection. The motion sensor is never powered, and the 2 MB flash chip is kept in deep power-down.
- The battery level is measured once a minute and is shown in the app.
