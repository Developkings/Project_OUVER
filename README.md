# Ouver

Ouver ("ouvir", to hear, + "ver", to see) is an offline Android app and a set of small wearables for deaf and hard-of-hearing people. It turns the speech around you into live captions on your phone and on a small display worn at the neck. It speaks what you type, it learns how you pronounce words, and it helps you practise speech sounds. Everything runs on your own phone: there are no accounts, no cloud and no analytics.

Ouver is a non-commercial community project, and **we are looking for people to help build it**. If you write Android or embedded code, design 3D-printed parts, work with speech, translate, or are deaf or hard of hearing and willing to test, please read [How you can help](#how-you-can-help).

<p align="center">
  <img src="docs/readme/captions-phone.webp" width="230" alt="Captions screen on a phone, showing captions from several speakers and a word recognised from the user's sound dictionary">
  &nbsp;&nbsp;
  <img src="docs/readme/captions-tablet.webp" width="320" alt="Captions screen on a tablet in portrait">
  <br><sub>Live captions on a phone and on a tablet. Each speaker is marked, and a word from the user's sound dictionary is recognised and offered to be spoken.</sub>
</p>

## Contents

- [What Ouver does](#what-ouver-does)
- [Screenshots](#screenshots)
- [An example at home](#an-example-at-home)
- [Project status](#project-status)
- [How you can help](#how-you-can-help)
- [Getting started](#getting-started)
- [Repository layout](#repository-layout)
- [Licences and credits](#licences-and-credits)

## What Ouver does

**Live captions.** The app recognises speech offline in English, Portuguese, French, German, Italian and Dutch, using the open-source Vosk engine. You download the languages you need once; after that, no network is used. Captions keep running with the screen off or the app in the background. Listening starts when speech is louder than the background noise and pauses in silence. A "Call me" mode shows nothing until someone says your name, and a caption history lets you read back what was said.

**Who is speaking.** Captions mark when a different person starts to speak (Speaker A, B, C) without any set-up. Family and friends can record a short voice sample, so their name appears before their captions; they are told what is stored and agree before recording. You can also record your own voice, so your own speech is not captioned.

**Speaking for you.** Text typed on the phone, or on a small Bla keyboard, is spoken aloud by the phone in the chosen language. The T9 keypad has predictive text in the style of old Nokia phones, and it learns your own words. A stored warning message can be spoken with one tap.

**Sound dictionary.** You teach the app how you pronounce a word or phrase by saying it a few times. When the app later picks up that pronunciation, it shows the word you meant, and it can speak it for you after a short pause or a confirm.

**Speech trainer.** For English and Portuguese, the trainer shows a target sound with a drawing of the mouth, tongue and voice needed to make it, and gives live visual feedback while you try: voice on or off, hiss, vowel position, loudness and length. A map shows the sounds you have reached. It is a practice aid, not speech therapy.

**The Ouver display.** A neck-worn display based on the Seeed XIAO nRF52840 Sense board with a 1.3 inch 128×64 OLED. It sits in front of the body, just under the jaw line, and shows captions, notifications you choose, predictive-text candidates and its battery level. Its own microphone can send speech to the phone, so captions work with the phone in a pocket. It uses Bluetooth Low Energy and stays at very low power while idle, because short battery life was the main problem of the first Ouver hardware.

**Other outputs.** The app also works with no hardware at all (phone-only mode), can send captions as notifications to any smartband or watch, and supports the USB cable monocle from the first version.

**Your data stays with you.** Settings, voice profiles, caption history, dictionary recordings and trainer progress are stored only on the phone. Android backup is off; you can save and load your own copy of the data from Settings. The only network use is downloading speech models, which are checked before use.

The app's screens are available in English, European Portuguese, German, French, Italian and Spanish, on phones and tablets, in portrait and landscape.

## Screenshots

These are screenshots of the current app. The names shown in them ("Ana", "Joana", "Grandfather Joaquim") are sample data.

<table>
  <tr>
    <td align="center"><img src="docs/readme/devices-phone.webp" width="200" alt="Devices screen with a connected Ouver display and two Bla keyboards"><br><sub><b>Devices</b>: the Ouver display, Bla keyboards, smartband</sub></td>
    <td align="center"><img src="docs/readme/voices-phone.webp" width="200" alt="Voices screen with the user's own voice and two known voices"><br><sub><b>Voices</b>: your voice and known people</sub></td>
    <td align="center"><img src="docs/readme/dictionary-phone.webp" width="200" alt="Sound dictionary with three taught words"><br><sub><b>Dictionary</b>: your own pronunciations</sub></td>
    <td align="center"><img src="docs/readme/trainer-phone.webp" width="200" alt="Speech trainer showing the sound 'a' with a mouth drawing and live feedback bars"><br><sub><b>Trainer</b>: target sound, mouth drawing, live feedback</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/readme/settings-phone.webp" width="200" alt="Settings list"><br><sub><b>Settings</b>: languages, Call-me mode, app language</sub></td>
    <td align="center" colspan="3"><img src="docs/readme/captions-speak-landscape.webp" width="600" alt="Captions screen on a phone in landscape, with a typed sentence spoken aloud"><br><sub><b>Landscape</b>: every screen has its own layout for each orientation</sub></td>
  </tr>
</table>

## An example at home

Maria is deaf. She does not hear what her family says, so she reads it: the words appear as text on the Ouver display she wears around her neck, and on her phone. At home the phone stays in her pocket, and in the Ouver app she has chosen the display's microphone as the audio source.

Her father comes into the kitchen and asks whether she wants coffee. The small microphone on the display picks up his voice, because it is louder than the background noise, and sends the audio to the phone over Bluetooth. The app turns it into text offline and sends the text back to the display. Maria glances down and reads the question. She answers by speaking, or types her answer on a Bla keyboard and lets the phone say it aloud for her father.

![Diagram: the family member speaks, the display's microphone sends audio to the phone, the phone sends captions back to the display. Below, a planned idea: a separate small microphone carried by the family member.](docs/readme/home-use.svg)

**What works today, and what does not yet.** The display's microphone picks up the people near Maria, at a distance of about 1 metre. All of this is written and tested in simulation; it has not yet run on a real board (see [Project status](#project-status)).

When her father talks from another room, his voice is too far from the display's microphone, and Maria sees nothing. **A small microphone that the other person carries with them is not part of Ouver yet.** It is an idea we would like help with: a one-to-one mode, in which one speaker is connected to one user. Her father would wear a small clip, for example a second XIAO nRF52840 Sense, and the phone would use that clip as its only audio source instead of the display's microphone. His words would then appear on Maria's display wherever they both are in the house. If this interests you, please open an issue to discuss it.

## Project status

Ouver started in 2021. The current version replaces the first app and the ESP32 hardware with one new Android app and new low-power wearables.

| Part | State |
|---|---|
| Android app: captions, voices, speaking, predictive text, sound dictionary, speech trainer, settings and data copy, six app languages | Built and tested (unit, instrumented and end-to-end tests on emulators) |
| Display firmware (Zephyr): Bluetooth link, text with accented letters, low-power idle, battery level, speech detection, audio from the board microphone | Built, **tested in simulation only** (`native_sim`); the boards have not arrived yet |
| Bla keyboard firmware (Zephyr): 4×4 T9 keypad and M5Stack CardKB builds | Built, **tested in simulation only** |
| Pairing a Bla keyboard from the app | Planned |
| 3D-printed neck holder and keyboard housings (OpenSCAD) | First models for testing; a more practical and attractive design is planned |
| Testing on real boards: pairing, power use, microphone, fit of the printed parts | Planned, waiting for the boards |
| Tuning the sound dictionary and trainer with recordings from deaf speakers | Planned, waiting for the recordings |
| Release: build guide, user guide, signed APK on GitHub Releases | Planned; there is no release yet |

## How you can help

We want people to help develop Ouver. You do not need to know the whole project; most work fits in one area.

- **Android (Kotlin and Jetpack Compose).** The app in `app/`, and the pure-Kotlin logic in `core/` (text, protocol, signal maths, matching, predictive text), which is tested on the JVM.
- **Zephyr firmware.** The display and keyboard firmware in `firmware/`, for the Seeed XIAO nRF52840 boards: power use, Bluetooth Low Energy, the PDM microphone and the OLED.
- **3D-printed parts (OpenSCAD).** Parametric sources in `hardware/scad/` for the neck holder and the keyboard housings, exported to `hardware/stl/`. These are first models for testing the hardware, and we want to design a more practical and attractive holder and housings. Design ideas, printing and test-fitting are very welcome.
- **Speech models and testing with deaf speakers.** The recogniser, the sound dictionary and the trainer still have to be tuned on real deaf speech. Recordings, testing sessions and speech-technology experience all help.
- **Translations.** The app's screens are in six languages; native speakers can review them and add the strings of new features.
- **Hardware testing.** Building a display or a keyboard, measuring current and battery life, and reporting what works.
- **New ideas**, such as the second-person microphone described [above](#an-example-at-home).

### Where to start

1. Build the part you are interested in with the steps in [Getting started](#getting-started), and run its tests.
2. Open an [issue](https://github.com/Developkings/Project_OUVER/issues) to say what you would like to work on, or to report a problem. For a larger change, please discuss it in an issue before you start.
3. Fork the repository and open a pull request. Please keep each pull request to one topic, and include the tests that cover it.

Please read the licences below before contributing: Ouver is free for non-commercial use only.

## Getting started

### Android app

You need JDK 17 or newer and the Android SDK with API level 36 (the app runs on Android 8.0, API 26, and newer).

```sh
./gradlew :app:assembleDebug    # build the debug app
./gradlew :core:test            # run the pure-Kotlin tests
./gradlew :app:testDebugUnitTest
```

On first start, download a speech language from Settings › Languages. Captions then work fully offline.

### Firmware

The firmware is built with Zephyr v4.5.0 in WSL (Ubuntu 24.04) or on Linux. The setup script installs Zephyr and its SDK into `/opt` (about 5 GB):

```sh
sudo bash firmware/tools/setup-zephyr-wsl.sh
west build -b xiao_ble/nrf52840/sense -d ~/build/display firmware/display
west build -b xiao_ble -d ~/build/bla-keypad firmware/bla
west build -b xiao_ble -d ~/build/bla-cardkb firmware/bla -- -DBLA_KEYBOARD=cardkb
west twister -T firmware/tests   # tests on native_sim, no board needed
```

Wiring and flashing are described in [`docs/build/display-wiring.md`](docs/build/display-wiring.md) and [`docs/build/bla-wiring.md`](docs/build/bla-wiring.md).

### 3D-printed parts

The OpenSCAD sources are in `hardware/scad/`, with the shared sizes in `hardware/scad/params.scad`, and the exported parts in `hardware/stl/`. These are first models, made to test the boards, display and battery. They are not the final design: we want to create a more practical and attractive design in the future. The print settings and a full build guide will follow.

## Repository layout

```
app/        Android app (Kotlin, Compose)
core/       Pure Kotlin module: text, protocol, signal maths, matching, predictive text
firmware/   Zephyr workspace: common/, display/, bla/, tests/
hardware/   OpenSCAD sources and exported STL
tools/      Analysis of the deaf speakers' recordings (JVM command line)
docs/       Wiring guides, Bluetooth protocol, README images
```

## Licences and credits

- The source code of the app and the firmware is licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE).
- Hardware files, drawings and documents are licensed under [CC BY-NC-SA 4.0 with the maker note](LICENSE-hardware-docs).

Ouver is built on open-source work. The main parts are:

- [Vosk](https://github.com/alphacep/vosk-api) for offline speech recognition and speaker identification, with the Vosk speech models (Apache-2.0; the optional accurate Dutch model is CC BY-NC-SA 4.0).
- Jetpack Compose, Room and other AndroidX libraries, Kotlin and kotlinx.coroutines (Apache-2.0).
- [Kable](https://github.com/JuulLabs/kable) for Bluetooth Low Energy (Apache-2.0) and [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) for the USB monocle (MIT).
- [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave for the predictive-text word lists (CC BY-SA 4.0).
- The fonts Bricolage Grotesque and Atkinson Hyperlegible Next (SIL Open Font License 1.1).
- The trainer's mouth drawings, traced from sagittal-section diagrams by Richard Wright and Dan McCloy on Wikimedia Commons (CC0).
- [Zephyr RTOS](https://github.com/zephyrproject-rtos/zephyr) and Nordic's hal_nordic for the firmware (Apache-2.0, BSD-3-Clause), and the X.Org misc-fixed font for the display (public domain).

Every library, model and asset, with its version, source and licence, is listed in [`THIRD_PARTY.md`](THIRD_PARTY.md). The app's About screen names OUVIR – Associação Portuguesa de Portadores de Próteses e Implantes Auditivos, which supports the project; its logo is used with permission and is not under an open licence.
