# Bla keyboards: wiring and flashing (M07b)

A Bla keyboard is a plain Seeed XIAO nRF52840 (not the Sense), a keyboard, a push button and a single-cell LiPo. It sends key presses to the phone, and the Ouver app turns them into words and speaks them. There are two kinds, each with its own firmware build:

- **Bla T9**: a 4×4 membrane keypad (keys 0–9, `*`, `#`, A–D).
- **Bla CardKB**: an M5Stack CardKB mini keyboard (full QWERTY, I2C).

The firmware was built and tested in simulation only. The checks on real boards are in milestone H1; the open questions are listed at the end.

## Parts

| Part | Notes |
|---|---|
| Seeed XIAO nRF52840 (plain) | The Sense version also works, but its microphone and motion sensor are not needed. |
| Push button, normally open | Deletes the pairing when held for 3 seconds (as on the display). |
| LiPo cell, 3.7 V, with a JST lead | Soldered to the BAT+ and BAT− pads under the board. The board charges it over USB-C. |
| **Bla T9:** 4×4 membrane keypad, 8-pin connector | The usual layout: `1 2 3 A` / `4 5 6 B` / `7 8 9 C` / `* 0 # D`. No diodes or resistors are needed. |
| **Bla CardKB:** M5Stack CardKB with its Grove cable | I2C address 0x5F. |
| **Bla CardKB:** P-channel MOSFET, logic level, SOT-23 (for example AO3401A), and a 100 kΩ resistor | Switches the CardKB's supply. The gate threshold must be well under 3.3 V (check the datasheet's V<sub>GS(th)</sub>). |

## Connections shared by both kinds

| XIAO pin | nRF52840 pin | Goes to |
|---|---|---|
| D1 | P0.03 | One leg of the button; the other leg to GND. The firmware turns on the pin's internal pull-up, so no resistor is needed. |
| BAT+ / BAT− pads | | The LiPo cell. Check the polarity before soldering: a reversed cell destroys the charger. |

These pins must stay free: P0.14 (it enables the battery measurement and is held LOW; HIGH can damage P0.31), P0.31 (battery voltage), P0.13 (charge current). D0 and D6 are free for later use.

## Bla T9: the keypad

The keypad's 8 wires are 4 rows and 4 columns. On most 4×4 membrane keypads, looking at the keys with the cable at the bottom, pins 1 to 4 (from the left) are rows 1 to 4 and pins 5 to 8 are columns 1 to 4. Check yours with a multimeter before soldering: pressing `1` must connect row 1 to column 1.

| XIAO pin | nRF52840 pin | Keypad wire | Keys on it |
|---|---|---|---|
| D2 | P0.28 | Row 1 | 1 2 3 A |
| D3 | P0.29 | Row 2 | 4 5 6 B |
| D4 | P0.04 | Row 3 | 7 8 9 C |
| D5 | P0.05 | Row 4 | * 0 # D |
| D7 | P1.12 | Column 1 | 1 4 7 * |
| D8 | P1.13 | Column 2 | 2 5 8 0 |
| D9 | P1.14 | Column 3 | 3 6 9 # |
| D10 | P1.15 | Column 4 | A B C D |

A wrong row or column order only swaps keys: fix the wires or the order of `row-gpios` and `col-gpios` in `firmware/bla/keypad.overlay`.

While no key is down, the columns are held LOW and the rows wait for a press with their pull-ups, so the idle keypad draws no current. A press wakes the chip, which then scans every 5 ms until all keys are up again.

## Bla CardKB: the keyboard and its power switch

The CardKB is powered only while the phone is connected (keys typed with no phone would go nowhere). D2 switches its supply through the P-channel MOSFET:

| From | To |
|---|---|
| XIAO 3V3 | MOSFET source |
| MOSFET drain | CardKB VCC (Grove red) |
| XIAO D2 (P0.28) | MOSFET gate |
| 100 kΩ resistor | between the MOSFET gate and its source (keeps the CardKB off while the XIAO starts) |
| XIAO GND | CardKB GND (Grove black) |
| XIAO D4 (P0.04) | CardKB SDA (Grove yellow) |
| XIAO D5 (P0.05) | CardKB SCL (Grove white) |

D2 LOW turns the CardKB on. The CardKB has its own I2C pull-ups, so add none. While it is off, the XIAO's I2C pins are disconnected inputs, so nothing feeds the unpowered keyboard through them.

The firmware reads the CardKB every 20 ms for 5 s after a key, otherwise every 100 ms. When it stops answering ten times in a row, the firmware switches it off for 100 ms and on again; after three such tries it only checks once a second, until it answers again (for example after being plugged back in).

## Build

In WSL (Ubuntu 24.04), with the Zephyr setup of `docs/build/display-wiring.md`:

```sh
. /opt/zephyr-ws/.venv/bin/activate
export ZEPHYR_BASE=/opt/zephyr-ws/zephyr
cd /opt/zephyr-ws
west build -b xiao_ble -d ~/build/bla-keypad <path to Ouver>/firmware/bla
west build -b xiao_ble -d ~/build/bla-cardkb <path to Ouver>/firmware/bla -- -DBLA_KEYBOARD=cardkb
```

The unit tests run on the PC: `west twister -T <path to Ouver>/firmware/tests -p native_sim` (suites `ouver.keyscan`, `ouver.cardkb` and `ouver.bla` cover the keyboards).

## Flash

1. Connect the XIAO by USB-C and double-tap its reset button. A USB drive of the UF2 bootloader appears.
2. Copy `~/build/bla-keypad/zephyr/zephyr.uf2` (or `bla-cardkb`) to that drive. The board restarts with the new firmware.

## Pairing

The keyboard has no screen, so the XIAO's small RGB LED shows what pairing is doing.

1. For 2 minutes after it starts, the keyboard is open for pairing: the LED flashes blue every 2 seconds.
2. Pair the keyboard with the phone. It is called `Bla T9` or `Bla CardKB`. Android shows a 6-digit code. (Pairing a keyboard from inside the Ouver app is a later app milestone, before H1.)
3. Type the code on the keyboard; the LED blinks blue for each digit. Then press `#` (T9) or Enter (CardKB).
   - Delete a digit with `A` (T9) or Backspace (CardKB). Cancel with `D` (T9) or Escape (CardKB).
   - Confirming with fewer than 6 digits, or typing a seventh, flashes the LED red; the code is not sent.
4. The LED shows green for 1 second when paired, red when pairing failed.

To move the keyboard to another phone, hold the button for 3 seconds. The LED flashes red, then blue every 2 seconds: the pairing window is open again for 2 minutes. A keyboard that already has a phone refuses every other phone.

## Keys and power

- The keyboard sends keys only, never text. What each key does is set in the app (`docs/handouts/milestone-07a.md`): 2–9 type, `*` next word, `0` space, `1` punctuation, `#` spell, A delete, B say, C warning, D clear, a held digit types the digit. On the CardKB, Enter says the text, Backspace deletes and Escape clears.
- The keypad reports a press, a hold after 600 ms, a repeat every 150 ms while held, and the release. The CardKB reports presses only.
- The Bluetooth link uses a 15 to 30 ms interval with a peripheral latency of 30, so the radio sleeps between keys but a key goes out at the next interval.
- A key pressed on the T9 while the phone is away makes the keyboard advertise fast again for 30 seconds, so the phone reconnects quickly.
- The battery level is measured once a minute and is shown in the app. The 2 MB flash chip is kept in deep power-down.

## To check in H1

- Pairing with a real phone, typing the passkey on both keyboards.
- That the CardKB runs reliably at 3.3 V (it is sold as a 5 V Grove module; the board has no 5 V supply on battery).
- Key delay and idle current with the 15 to 30 ms interval and latency 30; whether Android accepts those parameters.
- The keypad pin order of the bought keypad, and that no ghost keys appear in normal typing.
