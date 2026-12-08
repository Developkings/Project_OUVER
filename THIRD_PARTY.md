# Third-party software and content

Every library, model and asset that Ouver uses, with its source and licence. Versions are pinned in `gradle/libs.versions.toml`. A new entry needs the user's approval first (`docs/plan.md`). The attribution page in the app's settings is generated from this file (M11).

## Libraries in the app

The attribution page lists each row by the name before the first bracket, with its "Used for" text and the first licence named. The coordinates in backticks are what `scripts/check-attribution.mjs` matches against the Gradle files, so every runtime dependency must appear here as `group:name`.

| Library | Version | Licence | Source | Used for |
|---|---|---|---|---|
| Vosk for Android (`com.alphacephei:vosk-android`) | 0.3.75 | Apache-2.0 | https://github.com/alphacep/vosk-api | Speech recognition on the phone |
| JNA (`net.java.dev.jna:jna`, needed by Vosk) | 5.18.1 | Apache-2.0 (dual-licensed Apache-2.0 or LGPL-2.1; used under Apache-2.0) | https://github.com/java-native-access/jna | Connects Vosk to the app |
| Jetpack Compose (BOM `androidx.compose:compose-bom`: `androidx.compose.ui:ui`, foundation, `androidx.compose.material3:material3`, runtime, animation) | BOM 2026.06.00 (Compose 1.11.3, Material3 1.4.0) | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/compose | The screens |
| AndroidX Activity Compose (`androidx.activity:activity-compose`) | 1.13.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/activity | Opens the screens |
| AndroidX Core KTX (`androidx.core:core-ktx`) | 1.18.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/core | Android helpers |
| Kotlin standard library | 2.2.20 | Apache-2.0 | https://github.com/JetBrains/kotlin | The language the app is written in |
| kotlinx.coroutines (`org.jetbrains.kotlinx:kotlinx-coroutines-core`, `org.jetbrains.kotlinx:kotlinx-coroutines-android`) | 1.11.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines | Work in the background |
| Kable (`com.juul.kable:kable-core`), Bluetooth LE | 0.42.0 | Apache-2.0 | https://github.com/JuulLabs/kable | Bluetooth link to Ouver devices |
| Tuulbox coroutines (`com.juul.tuulbox:coroutines`, needed by Kable) | 8.1.0 | Apache-2.0 | https://github.com/JuulLabs/tuulbox | Needed by Kable |
| kotlinx-datetime, kotlinx-io (`core`, `bytestring`), atomicfu (needed by Kable) | 0.7.1, 0.8.0, 0.29.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx-datetime, https://github.com/Kotlin/kotlinx-io, https://github.com/Kotlin/kotlinx-atomicfu | Needed by Kable |
| Room (`androidx.room:room-runtime`, `androidx.room:room-ktx`), caption history | 2.8.5 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/room | Stores your data on the phone |
| AndroidX SQLite (`androidx.sqlite:sqlite`, `sqlite-framework`, needed by Room) | 2.6.2 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/sqlite | Needed by Room |
| AndroidX AppCompat (`androidx.appcompat:appcompat`), per-app language on Android 8 to 12 (M12d) | 1.7.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/appcompat | Shows the app in the language you choose |
| usb-serial-for-android (`com.github.mik3y:usb-serial-for-android`), USB cable monocle | 3.12.0 | MIT | https://github.com/mik3y/usb-serial-for-android (published on JitPack only; `settings.gradle.kts` limits JitPack to this group) | USB cable to the monocle |

Licence texts shipped in the APK, in `app/src/main/assets/licenses/`: `Apache-2.0.txt` (copied unchanged from an AndroidX library's `META-INF/.../LICENSE.txt`) and `MIT-usb-serial-for-android.txt` (the project's `LICENSE.txt`, which names its copyright holders).

These bring in further AndroidX and JetBrains libraries (lifecycle, savedstate, collection, annotation, emoji2, profileinstaller, startup, tracing, window, navigationevent, `org.jspecify:jspecify`, `org.jetbrains:annotations`, `com.google.guava:listenablefuture`). All are Apache-2.0. The full list: `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`.

## Word lists in the app

Predictive text (M07a) reads frequency-ordered word lists from FrequencyWords by Hermit Dave, built from OpenSubtitles 2018. They ship unchanged as separate data files in `core/src/main/resources/wordlists/`, never merged into code. Licence: the content is CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/); the repository's code is MIT. CC BY-SA asks for credit, a link to the licence and a note of changes (none), and any adapted list would have to keep the same licence. The app's attribution page (M11) must name the source, the author and the licence.

Source: https://github.com/hermitdave/FrequencyWords at commit `525f9b560de45753a5ea01069454e72e9aa541c6`, path `content/2018/<language>/<language>_50k.txt`.

| File | Language | SHA-256 of the file |
|---|---|---|
| `de_50k.txt` | German | d9e50546fd7e8b6fe6542a2b33c51d1331092b2a3916ec09f80d97856068705b |
| `en_50k.txt` | English | 5351ff405b1126ef555791dd4d9798a48e3e9a501a9fc481a9da957752cfb458 |
| `es_50k.txt` | Spanish | dcff3ad4316192f4dc4ff7d26e637c6ff314ef1ca0f3f720c5649018a71056c0 |
| `fr_50k.txt` | French | f81f7c570b6433764da99aa30f4dfb08d81c5926301377b709af23a13b1f9596 |
| `it_50k.txt` | Italian | bb96cdcb56d28342c1e909db6b2525448b7767136b7e86a2ccc649a1be66fc19 |
| `pt_50k.txt` | Portuguese | f97704382f97273ff59488b1885e7ac90d20f81fd92e5fbad3e3ce43633f495c |

## Fonts in the app

Bundled as files in `app/src/main/res/font/`, so the app never downloads fonts. Each licence text ships in the APK under `app/src/main/assets/licenses/`.

| Font | File | Licence | Source | SHA-256 of the file | Used for |
|---|---|---|---|---|---|
| Bricolage Grotesque (variable: opsz, wdth, wght), Copyright 2022 The Bricolage Grotesque Project Authors | `bricolage_grotesque.ttf` | SIL OFL 1.1 (`OFL-BricolageGrotesque.txt`) | https://github.com/google/fonts/tree/main/ofl/bricolagegrotesque (upstream: https://github.com/ateliertriay/bricolage) | 413e7357809ddd12fd80a96a8a396de0e401638d4acd3cb3e37532f0472ac682 | Titles |
| Atkinson Hyperlegible Next (variable: wght), Copyright 2020-2024 The Atkinson Hyperlegible Next Project Authors | `atkinson_hyperlegible_next.ttf` | SIL OFL 1.1 (`OFL-AtkinsonHyperlegibleNext.txt`) | https://github.com/google/fonts/tree/main/ofl/atkinsonhyperlegiblenext (upstream: https://github.com/googlefonts/atkinson-hyperlegible-next) | 5a455d1cfa099b601ab70751bb9673e8fe1854dc4500c80e1a220d0d75e31745 | Captions and text |

The files were renamed to Android resource names; their contents are unchanged. The OFL allows bundling and requires the licence to travel with the font.

## Supporter logo in the app (used with permission)

The About screen shows the logo of OUVIR – Associação Portuguesa de Portadores de Próteses e Implantes Auditivos, which supports the project (M09d-b). The logo is **not under an open licence**: it is used with the association's written permission, given to the project's author, and only to name the association as a supporter. It must not be reused elsewhere or changed beyond the steps below without asking the association.

Source: `docs/partners/ouvir-logo-white.webp` (2000×582, white on transparent), as supplied by the association. `scripts/make-partner-logo.py` scales it to 1000 px wide into `app/src/main/res/drawable-nodpi/partner_ouvir_logo.webp`, keeping its shape; the app tints it with a colour token so it shows on the app's theme.

## Libraries used only to build and test

| Library | Version | Licence | Source |
|---|---|---|---|
| Android Gradle plugin | 8.13.0 | Apache-2.0 | https://developer.android.com/build |
| Kotlin Gradle plugin, Compose compiler plugin | 2.2.20 | Apache-2.0 | https://github.com/JetBrains/kotlin |
| KSP (`com.google.devtools.ksp`), runs Room's code generator | 2.2.20-2.0.4 | Apache-2.0 | https://github.com/google/ksp |
| Room compiler (`androidx.room:room-compiler`) | 2.8.5 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/room |
| Gradle (wrapper) | 8.14.3 | Apache-2.0 | https://gradle.org |
| JUnit | 4.13.2 | EPL-1.0 (test only, not shipped) | https://junit.org/junit4 |
| AndroidX Test (runner, rules, ext-junit) | 1.7.0, 1.7.0, 1.3.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/test |
| kotlinx-coroutines-test | 1.11.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| Compose UI test (`androidx.compose.ui:ui-test-junit4`, test APK only; `ui-test-manifest`, debug builds only), approved by the user 2026-12-06 for M09d-b's screen tests | BOM 2026.06.00 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/compose-ui |

## Speech models (downloaded by the user, not shipped in the APK)

Vosk small models, Apache-2.0, from https://alphacephei.com/vosk/models. Each download is checked against the size and SHA-256 in `core/src/main/kotlin/org/ouver/core/model/ModelCatalog.kt`.

| Language | Model | Size |
|---|---|---|
| English | vosk-model-small-en-us-0.15 | 41.2 MB |
| Portuguese (Brazilian) | vosk-model-small-pt-0.3 | 32.5 MB |
| French | vosk-model-small-fr-0.22 | 42.2 MB |
| German | vosk-model-small-de-0.15 | 46.5 MB |
| Italian | vosk-model-small-it-0.22 | 49.7 MB |
| Dutch | vosk-model-small-nl-0.22 | 40.4 MB |
| Speaker identification (any language, M04c) | vosk-model-spk-0.4 | 13.9 MB |

More accurate models (M12d), offered as a second download for the same language. Each is checked against the size and SHA-256 below (also in `ModelCatalog.kt`).

| Language | Model | Size (bytes) | SHA-256 | Licence |
|---|---|---|---|---|
| English | vosk-model-en-us-0.22-lgraph | 130,557,655 | `d9838b4aaa82a75c4a17f5aca300eaca129aaab2a7cbf951bafbb500eb9c4334` | Apache-2.0 |
| Dutch | vosk-model-nl-spraakherkenning-0.6-lgraph | 105,951,663 | `ad3bdd17d19c99b6b9235669346fe79e871ecf0163b0b1efbe6d6b1ea88d9b5d` | CC BY-NC-SA 4.0 (https://creativecommons.org/licenses/by-nc-sa/4.0/) |

The Dutch accurate model is listed on the Vosk models page (https://alphacephei.com/vosk/models) under CC BY-NC-SA 4.0, which allows non-commercial use only. Ouver is free and non-commercial (user's approval, M12d). The languages page marks this model as non-commercial, and the attribution page names its licence.

## Drawing sources (not shipped)

The speech trainer's mouth drawings (M09b) are traced by `scripts/trace-drawings.mjs` from the sagittal-section diagrams by Richard Wright and Dan McCloy on Wikimedia Commons, which are released under CC0 1.0 (public domain dedication, https://creativecommons.org/publicdomain/zero/1.0/). The source files sit in `docs/drawings-source/` and are kept out of the APK; the app ships only the traced, restyled vector drawables with this project's own cue marks. CC0 asks for no credit; each generated drawable names its source file and authors in a header comment.

| File | Source |
|---|---|
| `IPA_a_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_a_Sagittal_Section.svg |
| `IPA_i_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_i_Sagittal_Section.svg |
| `IPA_u_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_u_Sagittal_Section.svg |
| `IPA_p_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_p_Sagittal_Section.svg |
| `IPA_F_Sagittal_Section.svg` (f) | https://commons.wikimedia.org/wiki/File:IPA_F_Sagittal_Section.svg |
| `IPA_b_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_b_Sagittal_Section.svg |
| `IPA_d_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_d_Sagittal_Section.svg |
| `IPA_t_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_t_Sagittal_Section.svg |
| `IPA_g_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_g_Sagittal_Section.svg |
| `IPA_v_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_v_Sagittal_Section.svg |
| `IPA_ng_Sagittal_Section.svg` (ŋ) | https://commons.wikimedia.org/wiki/File:IPA_%C5%8B_Sagittal_Section.svg |
| `IPA_eh_Sagittal_Section.svg` (ɛ) | https://commons.wikimedia.org/wiki/File:IPA_%C6%90_Sagittal_Section.svg |
| `IPA_oo_Sagittal_Section.svg` (ʊ) | https://commons.wikimedia.org/wiki/File:IPA_%C6%B1_Sagittal_Section.svg |
| `IPA_z_laminal_Sagittal_Section.svg` | https://commons.wikimedia.org/wiki/File:IPA_z_laminal_Sagittal_Section.svg |
| `IPA_sh_laminal_Sagittal_Section.svg` (ʃ) | https://commons.wikimedia.org/wiki/File:IPA_%CA%83_laminal_Sagittal_Section.svg |
| `IPA_k_Sagittal_Section.svg` (M09c) | https://commons.wikimedia.org/wiki/File:IPA_k_Sagittal_Section.svg |
| `IPA_m_Sagittal_Section.svg` (M09c) | https://commons.wikimedia.org/wiki/File:IPA_m_Sagittal_Section.svg |
| `IPA_n_Sagittal_Section.svg` (M09c) | https://commons.wikimedia.org/wiki/File:IPA_n_Sagittal_Section.svg |
| `IPA_s_laminal_Sagittal_Section.svg` (M09c) | https://commons.wikimedia.org/wiki/File:IPA_s_laminal_Sagittal_Section.svg |
| `IPA_zh_apical_Sagittal_Section.svg` (ʒ, M09c) | https://commons.wikimedia.org/wiki/File:IPA_apical_%C6%B7_Sagittal_Section.svg |
| `IPA_th_Sagittal_Section.svg` (θ, M09c) | https://commons.wikimedia.org/wiki/File:IPA_%CE%B8_Sagittal_Section.svg |
| `IPA_dh_Sagittal_Section.svg` (ð, M09c) | https://commons.wikimedia.org/wiki/File:IPA_%C3%B0_Sagittal_Section.svg |
| `IPA_rr_Sagittal_Section.svg` (ʁ, M09c) | https://commons.wikimedia.org/wiki/File:IPA_%CA%81_Sagittal_Section.svg |
| `IPA_nh_Sagittal_Section.svg` (ɲ, M09c) | https://commons.wikimedia.org/wiki/File:IPA_%C9%B2_Sagittal_Section.svg |
| `IPA_neutral_Sagittal_Section.svg` (rest position, M09c) | https://commons.wikimedia.org/wiki/File:Neutral_Sagittal_Section.svg |
| `IPA_jj_Sagittal_Section.svg` (ʝ, M09c) | https://commons.wikimedia.org/wiki/File:IPA_%CA%9D_Sagittal_Section.svg |
| `IPA_r_retroflex_Sagittal_Section.svg` (ɽ, M09c) | https://commons.wikimedia.org/wiki/File:IPA_%C9%BD_retroflex_Sagittal_Section.svg |

Sounds without a source file of their own are drawn from the nearest one (listed in `scripts/trace-drawings.mjs`), with their own cue marks and voicing.

## Test content

| File | Licence | Source |
|---|---|---|
| `tests/fixtures/audio/10001-90210-01803.wav` | Apache-2.0 | Vosk's demo recording (vosk-android-demo, Apache-2.0); copied from the old app in `legacy/`. |
| `tests/fixtures/audio/board-stream-10001.bin` (M06) | Apache-2.0 | The recording above as the board streams it (AUDIO packets), made by `firmware/tools/board-stream.c`; test data only. |
| `tests/adpcm/vectors.tsv` (M06) | generated here | IMA ADPCM test vectors made with CPython's `audioop` by `tests/tools/make-adpcm-vectors.py`. |
| `tests/fixtures/audio/trainer-pt/` (M09c) | generated here | Spoken by Piper with the pt_PT "tugão" voice (below); used only as test data. |
| `tests/fixtures/audio/bench/tugao-pt-pt-sentence.wav` (M09e) | generated here | One pt-PT sentence spoken by Piper with the same voice; the captions model bench's test clip (debug builds only). |

## Test-only tools (installed outside the repo, never shipped)

| Tool | Version | Licence | Source |
|---|---|---|---|
| Piper (`piper-tts`), makes the Portuguese trainer takes | 1.9.0 | GPL-3.0 | https://github.com/OHF-Voice/piper1-gpl |
| Piper voice pt_PT "tugão" medium | piper-voices | The voice's model card gives one licence, CC0, for its training dataset, and names no licence for the model itself. The piper-voices repository on Hugging Face is marked MIT. The card says the voice was fine-tuned from the US English hifi_tts_92 base model. | https://huggingface.co/rhasspy/piper-voices (`pt/pt_PT/tugão/medium`) |

Piper is GPL-3.0, so it never enters the app or the repo: it runs from a venv outside the project, and only its audio output is kept as test fixtures.

## Captions model bench (M09e, debug builds only, never in a release or beta APK)

A test of whether a European Portuguese captions model can run on a phone (user, 2026-12-06). Nothing here ships: `scripts/check-release-bench.mjs` proves the release and beta APKs carry none of it. The attribution page does not list it, because only release builds are attributed (`scripts/check-attribution.mjs` skips `debugImplementation`).

| Item | Version | Licence | Source |
|---|---|---|---|
| sherpa-onnx Android library (`sherpa-onnx-2.0.3.aar`, a local file in git-ignored `app/debug-libs/`, SHA-256 `4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50`; fetched by `scripts/get-sherpa-onnx.mjs`) | 2.0.3 | Apache-2.0 | https://github.com/k2-fsa/sherpa-onnx (release v2.0.3; not on Maven Central) |
| ONNX Runtime (inside the sherpa-onnx library) | as bundled | MIT | https://github.com/microsoft/onnxruntime |
| NVIDIA Nemotron 3.5 ASR Streaming 0.6B, sherpa-onnx int8 export, 560 ms chunks (`sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-560ms-int8-2026-06-11.tar.bz2`, 475,271,763 bytes, SHA-256 `c6bf5e0df765f9d5b43bc9e0536d4b4b3e7d40bdf5ecf13e45f134c51c05ae3a`). Copied to the device by hand; never committed, never on Google Drive. | 2026-06-11 | OpenMDW-1.1 | https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models, model card https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b |

## Display firmware (M05, `firmware/`)

The Bla keyboard firmware (M07b, `firmware/bla`) uses the same components except the font, and adds no others. The M5Stack CardKB is a part bought by the user; no code of its own is used.

Built with `firmware/tools/setup-zephyr-wsl.sh`, which fetches these outside the repo (`/opt/zephyr-ws` in WSL). Only the font is copied into the repo.

| Component | Version | Licence | Source | Used for |
|---|---|---|---|---|
| Zephyr RTOS, with its Bluetooth LE host and controller | v4.5.0 | Apache-2.0 | https://github.com/zephyrproject-rtos/zephyr | Kernel, drivers, Bluetooth |
| Zephyr SDK (arm-zephyr-eabi toolchain) | 1.0.1 | Apache-2.0 and the toolchain's own licences (GCC: GPL-3.0 with the runtime library exception, so the firmware is not affected) | https://github.com/zephyrproject-rtos/sdk-ng | Compiler, build only |
| hal_nordic (nrfx) | as pinned by Zephyr v4.5.0 | BSD-3-Clause | https://github.com/zephyrproject-rtos/hal_nordic | nRF52840 peripherals |
| CMSIS, CMSIS 6 | as pinned by Zephyr v4.5.0 | Apache-2.0 | https://github.com/zephyrproject-rtos/cmsis, https://github.com/zephyrproject-rtos/CMSIS_6 | Cortex-M support |
| Mbed TLS, TF-PSA-Crypto (and its drivers) | as pinned by Zephyr v4.5.0 | Apache-2.0 (Mbed TLS is dual-licensed Apache-2.0 or GPL-2.0-or-later; used under Apache-2.0) | https://github.com/zephyrproject-rtos/mbedtls, https://github.com/zephyrproject-rtos/tf-psa-crypto | The PSA crypto API that Bluetooth pairing (LE Secure Connections) needs |
| X.Org misc-fixed 6x12 font (`6x12.bdf`) | misc-misc master, 2026-12-06 | Public domain ("Public domain font. Share and enjoy.") | https://gitlab.freedesktop.org/xorg/font/misc-misc/-/raw/master/6x12.bdf | Display text; converted to `firmware/display/src/font_6x12.c` by `firmware/tools/bdf-to-c.mjs` (206 glyphs kept) |

## Licence texts

- `LICENSE`: PolyForm Noncommercial 1.0.0, for the code of this project.
- `LICENSE-hardware-docs`: CC BY-NC-SA 4.0 with the maker note, for hardware files, drawings and documents.
