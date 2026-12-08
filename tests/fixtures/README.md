# Test fixtures

Test content only, English only. Nothing here goes into a release build.

## audio/10001-90210-01803.wav

Vosk's demo recording (Apache-2.0), used by `VoskWavTest`. See `THIRD_PARTY.md`.

## sample-session.zip

A recording-test export as the phone writes it (`manifest.tsv` plus one 16 kHz WAV per take), read by
`tools/analyze` (M03 Done when 2) and by `AnalyzeTest`.

- **Speakers:** three, all synthetic, made with the Windows speech voices on this PC, with no outside
  service and no network:
  - 01: Microsoft Zira (en-US), plain pronunciation;
  - 02: Microsoft Hazel (en-GB), plain pronunciation;
  - 03: Microsoft Zira with deliberately altered pronunciation (fish → "fiss", seven → "sebben",
    water → "wodda", ba → "mba").
- **Prompts:** fish, seven, water (words) and ba (syllable), five takes each, 60 takes in all. Takes
  differ in speed, pitch, loudness and background noise.
- **What Vosk heard:** filled in by Vosk itself (`vosk-model-small-en-us-0.15`) on the test emulator,
  through the same `TakeRecognizer` the recording test uses on the phone.
- **Licence:** generated here, no third-party content; the voices' output is used only as test data.

### Making it again

1. Raw takes (Windows only):
   `powershell -File tests/tools/make-sample-takes.ps1 -Out app/build/fixture-raw`
2. Build the APKs, which then carry the raw takes as test assets:
   `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest`
3. Recognise and pack them on the test emulator (AVD `Medium_Phone`, port 5580), through the
   heavy-job wrapper:
   `node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash tests/tools/make-sample-session.sh`

The script boots the emulator, runs `SampleSessionTest`, pulls the zip into this folder and shuts the
emulator down. A new Vosk model may hear some takes differently; the report's measures then change.

## voices

Voice identification (M04c). Two parts: the audio in `audio/voices/` (read by the instrumented tests)
and the speaker vectors in `voices/vectors.tsv` (read by the core tests).

- **Speakers:** all synthetic, made with the Windows speech voices on this PC, offline:
  - `zira`: Microsoft Zira (en-US, SAPI desktop voice);
  - `george`, `hazel`, `susan`: Microsoft George, Hazel and Susan (en-GB, OneCore voices);
  - `deep`: Susan at 0.8× speed, which the speaker model hears as another person.

  Hazel and Susan sound alike (cosine 0.94 between their centroids): the "two close voices" case.
  The fifth, unknown speaker is the real man of Vosk's demo recording (`audio/10001-90210-01803.wav`).
- **Sentences:** per speaker, 4 enrolment sentences (`e1`–`e4`), 3 held-out sentences (`h1`–`h3`)
  and one word too short for a vector (`s1`, "Yes."). `audio/voices/manifest.tsv` lists file, voice,
  role and text. The tests join clips into conversations themselves, with 2 s of silence between them.
- **Vectors:** each sentence's x-vector from `vosk-model-spk-0.4`, as Vosk computes it on the test
  emulator, with its frame count. Vectors of synthetic voices only: no real person's voice is stored.
- **Licence:** generated here, no third-party content; the voices' output is used only as test data.

### Making it again

1. Audio (Windows only):
   `powershell -NoProfile -File tests/tools/make-voice-audio.ps1 -Out tests/fixtures/audio/voices`
2. Build the APKs, which carry the audio as test assets:
   `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest`
3. Vectors, on the test emulator (AVD `Medium_Phone`, port 5580), through the heavy-job wrapper:
   `node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash tests/tools/make-voice-vectors.sh`

The script runs `VoiceVectorsTest`, pulls `voice-vectors.tsv` into `voices/` and shuts the emulator
down. New vectors can move the scores the core tests check; re-run `:core:test` after making them.

## dictionary.zip

The sound dictionary (M08), read by `./gradlew :tools:run --args="dictionary tests/fixtures/dictionary.zip"`
and by `DictionaryEvalTest`. `manifest.tsv` lists user, word, role (`teach`, `held` or `oov`), take
and file; the WAVs are 16 kHz mono 16-bit.

- **Users:** two, both synthetic, made with the Windows speech voices on this PC, offline:
  - `test`, Microsoft Zira (en-US): 50 words and short phrases, 16 of them respelled for an altered
    pronunciation (water → "wodda", bathroom → "baffroom", banana → "nana", ...). Five takes each:
    takes 1 to 3 are taught, takes 4 and 5 are held out and said faster or slower than any taught
    take. Then 50 out-of-vocabulary takes, the first 10 near neighbours of taught words (waiter,
    coffin, dish, heaven, bed, shop, pen, boat, kitten, door).
  - `tune`, Microsoft Hazel (en-GB): 15 words (5 altered), five takes each, and 15 out-of-vocabulary
    takes. The matching limits were chosen on this user only (`--tune`), so the `test` numbers are
    measured on takes the limits never saw.
- **Takes** differ in speed, pitch, loudness and background noise; silence at both ends is cut to 0.1 s.
- **Licence:** generated here, no third-party content; the voices' output is used only as test data.

### Making it again (Windows only)

`powershell -NoProfile -File tests/tools/make-dictionary-takes.ps1 -Out tests/fixtures/dictionary.zip`

The noise is seeded, so the same voices give the same takes. After making it, run
`./gradlew :tools:run --args="dictionary tests/fixtures/dictionary.zip --tune"` and `:tools:test`.

## trainer

The speech trainer (M09a). Two parts, both test content, English only:

- `audio/trainer/`: recorded takes read by `RecordedSamplesTest`; `manifest.tsv` lists file, voice,
  role, target and text. 112 WAVs, 16 kHz mono 16-bit, 0.2 s of quiet before each take, seeded noise.
- `trainer/exercises-test-en.tsv`: a seven-exercise set for the loader and map tests. Never shipped.

- **Speakers:** the Windows speech voices on this PC, offline: Zira (en-US, SAPI desktop voice),
  George, Hazel and Susan (en-GB, OneCore). **No Portuguese voice is installed** (checked
  2026-12-05: the only voices are Zira and Hazel desktop, George, Hazel and Susan OneCore), so the
  Portuguese rules are checked on these English takes: none of them may read as a voiced stop.
  Recorded Portuguese takes come from Piper since M09c (section "trainer-pt").
- **Roles per speaker:** `stop` pah bah tah dah kah gah at medium and slow speed; `hiss` sea she sue
  shoe sip ship; `held` heed head hard hoard who'd at medium speed (calibration) and fast (held out).
- **What the voices cannot show** (measured, see `RecordedSamplesTest`): the OneCore voices say "pah"
  and "kah" with a short lag (5 to 15 ms), George says "tah" with a short lag, and Zira's "pah" has
  no release that can be measured, so only Zira's tah and kah, and Hazel's and Susan's tah carry a
  voiceless long lag. Hazel and Susan put sh at 4 to 5.4 kHz, above the fixed 3.5 kHz boundary.
- **Licence:** generated here, no third-party content; the voices' output is used only as test data.

### Making it again (Windows only)

`powershell -NoProfile -File tests/tools/make-trainer-audio.ps1 -Out tests/fixtures/audio/trainer`

## trainer-user

The user's own voice on a real phone (M09e item 3), read by `UserRecordedSamplesTest`. Test content,
never shipped: only the debug build packs the «ma» and «na» takes, as the captions model bench's
clips (M09e item 4); `scripts/check-release-bench.mjs` proves release and beta APKs have none. `audio/trainer-user/manifest.tsv` lists file, voice, role,
target and text. 40 WAVs, 16 kHz mono 16-bit: «ma» «na» «ba» «pa» «ta» «da» (role `syllable`) and
«mala» «nada» (role `word`), 5 takes each.

- **Source:** recorded by the user on 2026-12-06 with the debug build's recording mode (a one-off
  prompt list of these 8 items), exported as `ouver-recordings-20261206-1934.zip`.
- **What they show:** each take starts with about 140 ms of exact zeros, then a click at 146-166 ms
  (the microphone opening), which `MicStart` drops. The «n» hum lasts only 10-25 ms before the vowel.
- **Licence:** the user's own recordings, given for this project's tests. Not to be shared further.

## trainer-pt

European Portuguese takes for the speech trainer (M09c), read by `PortugueseRecordedSamplesTest`.
Test content, never shipped. `audio/trainer-pt/manifest.tsv` lists file, voice, role, target and
text. 56 WAVs, 16 kHz mono 16-bit, 0.2 s of quiet before each take, the same seeded noise as `trainer`.

- **Speaker:** Piper 1.9.0 (`piper-tts`, GPL-3.0, a test tool installed outside the repo, never
  shipped) with the pt_PT "tugão" medium voice. One synthetic voice; real speakers come in T1.
  Both noise scales are 0, so a run always gives the same takes (Piper's defaults vary per run).
- **Roles:** `hiss` sassá chachá sisi xixi susu chuchu at medium and slow speed (s against sh);
  `held` di pê vá pô du at medium (calibration) and fast (held out); `stop` pá bá tá dá cá gá.
  Review round 2, each slow and slower: `s1` sá si su ssá sssá; `o` ô avô bolo ovo ó avó;
  `carrier` uma bá, uma dá, uma gá.
- **What the voice cannot show** (measured 2026-12-05; frame numbers in the M09c handout):
  - b d g have no voicing before the release, so voicing stays tested on synthetic samples.
  - At normal speed its word-initial s is 0 to 45 ms long and its middle s is part voiced or not a
    hiss; said slowly on its own (`s1`) the s is a clean hiss.
  - "pô", and its a at about 120-140 Hz, are too irregular for the voice detector, so they and pá,
    cá and medium "chachá" give no vowel. o is measured inside words (`o`).
  - "uma bá" carriers are two syllables, which the analyser does not take, so they show nothing.
  - One-syllable "chá" and "xi" put a burst before the hiss, so they read as stops.
- **Licence:** generated here. The voice's model card gives CC0 for its training dataset and names
  no licence for the model. The piper-voices repository is marked MIT. The output is test data only.

### Making it again

`pip install piper-tts==1.9.0` in a venv outside the repo, fetch `pt_PT-tugão-medium.onnx` and its
`.onnx.json` from https://huggingface.co/rhasspy/piper-voices (`pt/pt_PT/tugão/medium`), then:

`node tests/tools/make-trainer-audio-pt.mjs <venv python> <model.onnx> tests/fixtures/audio/trainer-pt`

## bench

The captions model bench's test clip (M09e item 4), packed only into the debug build's assets
(`bench/`), together with the «ma» and «na» takes of `trainer-user`.

- `audio/bench/tugao-pt-pt-sentence.wav`: «Bom dia. Hoje vou ao mercado comprar pão e fruta, e
  depois apanho o comboio para Lisboa.» Piper 1.9.0 with the pt_PT "tugão" medium voice, both noise
  scales 0, 22.05 kHz mono 16-bit as Piper writes it (the bench brings it to 16 kHz), 5.1 s.
- **Licence:** generated here, like `trainer-pt`. Test data only.
- **Making it again:** write the sentence to a text file, then run
  `<venv python> -I -m piper -m <pt_PT-tugão-medium.onnx> -i <text file> -f tests/fixtures/audio/bench/tugao-pt-pt-sentence.wav --noise-scale 0 --noise-w-scale 0`.
