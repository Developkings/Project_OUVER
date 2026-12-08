# Ouver device protocol, version 1

This is the wire format between the Ouver app and every Ouver device: the wireless display (M05), audio from the board (M06) and the Bla keyboards (M07). It is fixed at the end of M04. Changing it afterwards is an Ask first item (`docs/plan.md`).

The app's implementation is `core/src/main/kotlin/org/ouver/core/protocol/`. The byte examples in `tests/protocol/vectors.tsv` are the shared test vectors: the app's tests decode and encode every line, and the firmware's tests (M05, M07b) must do the same.

All numbers are unsigned and little-endian unless a field says otherwise. "Byte" means one octet.

## 1. Roles and transport

- The phone is the GATT central; each device is a GATT peripheral. One device talks to one phone.
- The app asks for an ATT MTU of 247 after connecting. A device must accept at least 247. If the link ends up with a smaller MTU, everything still works except audio (section 6.3), which needs 247.
- A **packet** is one GATT write or one notification. It is at most `ATT_MTU − 3` bytes, so 244 bytes at MTU 247 and 20 bytes at the BLE minimum MTU of 23.
- The phone writes with **Write Request** (with response), so each packet is acknowledged by the device before the next one goes out. The device sends with **notifications**.

## 2. GATT layout

The Ouver service UUID is in the advertising data, so the app scans for it alone. The advertised name is `Ouver display`, `Bla T9` or `Bla CardKB`.

| Service or characteristic | UUID | Properties | Content |
|---|---|---|---|
| Ouver service | `4f550100-8e4a-4c6e-9b5a-0d0a4f757665` | | |
| Info | `4f550101-8e4a-4c6e-9b5a-0d0a4f757665` | read | one INFO packet (6.4) |
| Control | `4f550102-8e4a-4c6e-9b5a-0d0a4f757665` | write | packets from phone to device (section 5) |
| Events | `4f550103-8e4a-4c6e-9b5a-0d0a4f757665` | notify | packets from device to phone (6.1, 6.2, 6.5) |
| Audio | `4f550104-8e4a-4c6e-9b5a-0d0a4f757665` | notify | AUDIO packets (6.3); only on devices with a microphone |
| Battery service | `0000180f-0000-1000-8000-00805f9b34fb` | | standard Bluetooth SIG service |
| Battery Level | `00002a19-0000-1000-8000-00805f9b34fb` | read, notify | one byte, 0 to 100 percent |

Battery uses the standard service, not an Ouver message, so any BLE tool can read it. A value above 100 is a damaged value: the app ignores it and keeps the last good one.

## 3. Security: only the paired phone can write

1. **Bonding with LE Secure Connections only** (no legacy pairing), with MITM protection:
   - The display shows a 6-digit passkey on its screen; the user types it into Android's pairing dialog (device IO capability DisplayOnly).
   - A keyboard has no screen: Android shows the passkey and the user types it on the keyboard and presses `#` (T9) or Enter (CardKB) (device IO capability KeyboardOnly).
2. **Every Ouver characteristic, the Battery Level and each notification's CCCD need an encrypted, authenticated link** (Zephyr `BT_GATT_PERM_READ_AUTHEN` and `BT_GATT_PERM_WRITE_AUTHEN`). An unbonded phone gets "insufficient authentication" and can neither read, write nor subscribe.
3. **One bond per device.** A device that holds a bond refuses every new pairing request, so a second phone cannot pair while the first is paired. The bonded device connects only to its bonded phone (filter accept list).
4. **Pairing window:** a device with no bond accepts pairing for 120 s after it starts. A held button press (3 s) deletes the bond and opens the window again; this is the only way to move a device to another phone. M05 and M07b document the button.
5. The app bonds explicitly before it reads or writes anything. It keeps the device's address and connects only to that address afterwards.

## 4. Packets

Every packet on Info, Control, Events and Audio has a 4-byte header:

| Offset | Size | Field |
|---|---|---|
| 0 | 1 | `version`: protocol version, `1` |
| 1 | 1 | `type`: message type (sections 5 and 6) |
| 2 | 1 | `id`: message number. The sender counts it up by one per message and wraps from 255 to 0. All fragments of one message share it. |
| 3 | 1 | `fragment`: bits 0–6 are the fragment index (0 to 127); bit 7 is set on the last fragment |
| 4 | n | a piece of the message payload |

- **Fragmenting:** the sender cuts the payload into pieces of at most `packet size − 4` bytes and sends them in order, index 0 first. A message of one fragment has `fragment = 0x80`. A payload is at most **1024 bytes**. An empty payload is one packet with no payload bytes.
- **Reassembly:** fragment 0 starts a message and drops any unfinished one. Each later fragment must have the same `id` and `type` and the next index; otherwise the unfinished message is dropped as damaged. The message is decoded when its last fragment arrives. A dropped link drops any unfinished message.
- **Wrong version:** a packet whose `version` is not one the receiver speaks is refused whole, never guessed at. A device answers with REFUSED (6.5), reason 1. The app shows "this device needs an update" and sends nothing more to it.
- **Unknown type:** refused with reason 4. A device ignores reserved bits in flag fields, and a sender always sends them as 0.
- **Text** is UTF-8. The receiver checks it strictly: a payload with invalid UTF-8 (for example an accented letter cut in half) is refused with reason 5. Text is always cut at character boundaries, never at byte positions (`docs/rules.md`, rule 2).

## 5. Phone to device (Control)

### 5.1 PAGE, type `0x01`

Shows one screenful. It replaces what the display shows.

| Offset | Size | Field |
|---|---|---|
| 0 | 1 | `kind`: 0 caption, 1 notification, 2 candidates (predictive text), 3 status |
| 1 | 1 | `flags`: bit 0 = more pages of the same text follow; other bits 0 |
| 2 | 1 | `labelLength`: bytes of label, 0 to 32 |
| 3 | `labelLength` | `label`: UTF-8, the speaker's name or the notifying app's name; empty for none |
| 3 + `labelLength` | rest | `lines`: UTF-8, each line followed by a newline byte `0x0A` |

- **Devices never wrap text.** The app (M04b's wrapper in `core/`) sends ready-made lines that fit the display: no more lines than `rows` and no line wider than `columns` of the device's INFO (6.4). If a line is still too wide, the device cuts it at the last whole character that fits and never moves the rest to another line.
- Each line ends with a real newline byte, never the two characters `/n` (`docs/rules.md`, rule 1). The last line ends with one too. `lines` holds no other control characters (bytes below `0x20`).
- `lines` may be empty: the device then shows only the label, or nothing.
- The display wakes for a page and turns itself off after a quiet time of its own choice, unless MODE says to keep it on.

### 5.2 CLEAR, type `0x02`

Empty payload. The device clears the screen and may turn the display off.

### 5.3 MODE, type `0x03`

| Offset | Size | Field |
|---|---|---|
| 0 | 1 | `mic`: 0 off, 1 detect (send SPEECH events), 2 stream (send AUDIO while speech is heard) |
| 1 | 1 | `flags`: bit 0 = keep the display on; other bits 0 |

A device without a microphone refuses `mic` 1 and 2 with reason 6. Stream on a link with an MTU under 247 is refused with reason 6. After a new connection the device starts with `mic` 0 and flags 0, and the app sends MODE again.

## 6. Device to phone

### 6.1 SPEECH, type `0x81` (Events)

One byte: 1 = speech louder than the background started, 0 = it ended.

### 6.2 KEY, type `0x82` (Events)

| Offset | Size | Field |
|---|---|---|
| 0 | 1 | `source`: 0 T9 keypad, 1 CardKB |
| 1 | 1 | `code`: T9: the key's ASCII character `0`–`9`, `*`, `#`, `A`–`D`. CardKB: the byte the CardKB reports, unchanged. |
| 2 | 1 | `action`: 0 released, 1 pressed, 2 held (600 ms), 3 repeat while held |

Keyboards send keys only, never text. The app does the predictive text (M07).

### 6.3 AUDIO, type `0x90` (Audio)

Always one fragment (`fragment = 0x80`), sent only while MODE `mic` is 2 and speech is heard. 16 kHz mono IMA ADPCM, one independent block per packet:

| Offset | Size | Field |
|---|---|---|
| 0 | 2 | `sequence`: frame number, counts up by one and wraps; a gap means lost frames |
| 2 | 1 | `codec`: 1 = IMA ADPCM, 16 kHz, mono |
| 3 | 2 | `predictor`: first sample of the block, signed 16-bit |
| 5 | 1 | `stepIndex`: 0 to 88 |
| 6 | 2 | `sampleCount`: samples after the first one |
| 8 | ⌈`sampleCount`/2⌉ | 4-bit codes, low nibble first |

At MTU 247 a packet carries up to 232 code bytes, so 464 samples (29 ms).

### 6.4 INFO, type `0xA0` (Info, read)

One fragment, read by the app right after bonding and on every connection.

| Offset | Size | Field |
|---|---|---|
| 0 | 1 | `kind`: 1 Ouver display, 2 Bla T9, 3 Bla CardKB |
| 1 | 3 | firmware version: major, minor, patch |
| 4 | 1 | `columns`: characters per line (0 for no display) |
| 5 | 1 | `rows`: lines per page (0 for no display) |
| 6 | 2 | `width` in pixels |
| 8 | 2 | `height` in pixels |
| 10 | 1 | `features`: bit 0 display, bit 1 microphone, bit 2 keys, bit 3 audio stream |

The packet's `version` tells the app which protocol the device speaks, before it writes anything. `columns` and `rows` are the display profile used by the app's wrapper.

### 6.5 REFUSED, type `0x83` (Events)

| Offset | Size | Field |
|---|---|---|
| 0 | 1 | `type` of the refused message |
| 1 | 1 | `id` of the refused message |
| 2 | 1 | `reason`: 1 wrong version, 2 damaged (fragments out of order), 3 too long, 4 unknown type, 5 bad payload (too short, bad UTF-8, value out of range), 6 not supported by this device |

## 7. Payload rules shared by every message

- A payload shorter than its fixed fields is refused with reason 5.
- Bytes after the fixed fields of SPEECH, KEY, MODE, INFO and REFUSED are ignored, so a later revision may append fields.
- A value out of range (an unknown `kind`, `mic` 3, `stepIndex` 89, `labelLength` 33) is refused with reason 5.

## 8. Connection behaviour

- **Reconnect:** when the link drops, the app reconnects to the bonded address by itself, first after 0.5 s, then with waits doubling to at most 2 s during the first minute, then every 10 s, for as long as the user has not chosen Disconnect. It sends MODE and the last page again after each reconnect, so the display shows the current state.
- **Two sends at once** are queued in the app: one message is fully sent before the next one starts.
- **Link lost mid-message:** the app counts the message as not delivered; the device drops the unfinished message.
- **Idle power** (M05): long connection interval when idle, short while pages or audio flow. The device chooses; the app does not request intervals.
