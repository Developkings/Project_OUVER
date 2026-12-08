#!/usr/bin/env bash
# M09e Done when 1 and 2 on a device.
#  - Instrumented tests (CLASSES, default CalibrationPromptTest: the calibration phrase is whole at the
#    4 sizes and the largest font).
#  - Caption start timing (Done when 1): captions are started STARTS times from the app's screen, with
#    the speech fixture as the microphone, and the start timing log (tag OuverStart: step names and
#    milliseconds only) is printed for each start. "recognizer" is when captions are listening.
# Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m09e-fixes.sh
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
# CLASSES=none skips the instrumented tests; STARTS=n sets the number of caption starts (default 3).
set -u
AVD=Medium_Phone
PORT=5580
SERIAL=emulator-$PORT
SDK="${LOCALAPPDATA:-}/Android/Sdk"
ADB="$SDK/platform-tools/adb"
EMU="$SDK/emulator/emulator"
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
command -v cygpath >/dev/null && ROOT="$(cygpath -m "$ROOT")"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="$ROOT/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
WAV="$ROOT/tests/fixtures/audio/10001-90210-01803.wav"
PKG=org.ouver.app
SVC=$PKG/.service.CaptionService
CLASSES="${CLASSES:-$PKG.ui.CalibrationPromptTest}"
STARTS="${STARTS:-3}"
a() { "$ADB" -s "$SERIAL" "$@"; }
fails=0

[ -f "$APK" ] && [ -f "$TEST_APK" ] || { echo "FAIL build the debug and test APKs first"; exit 1; }

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
trap stop EXIT
start_emulator

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }
a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
a shell pm grant $PKG android.permission.RECORD_AUDIO
a shell pm grant $PKG android.permission.POST_NOTIFICATIONS

if [ "$CLASSES" != none ]; then
  # am instrument, not connectedAndroidTest: the latter uninstalls the app and the speech model with it.
  # One class at a time, so a crash names its class and the others still run.
  # TOGETHER=1 runs the whole list in one test process instead (state that outlives one class).
  list="${CLASSES//,/ }"
  [ "${TOGETHER:-0}" = 1 ] && list="$CLASSES"
  for cls in $list; do
    a logcat -c
    result="$(a shell am instrument -w -e class "$cls" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r')"
    echo "== $cls: $(echo "$result" | grep -E '^OK \(|^Tests run|shortMsg' | tr '\n' ' ')"
    echo "$result" | grep -E -A12 "^[0-9]+\) "
    if ! echo "$result" | grep -q "^OK ("; then
      fails=$((fails + 1))
      a logcat -d -b crash | tr -d '\r' | grep -E "FATAL|Exception|Error|Abort|signal|  at |#0[0-9] pc" | head -25
    fi
  done
fi

if [ "$STARTS" -gt 0 ]; then
  if ! a shell run-as $PKG test -f files/models/en-us/.installed; then
    # VoskWavTest installs the English model with the app's checked installer.
    a shell am instrument -w -e class org.ouver.app.speech.VoskWavTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r' | grep -q '^OK' \
      || { echo "FAIL VoskWavTest could not install the English model"; exit 1; }
  fi
  a push "$WAV" /data/local/tmp/ouver-test.wav >/dev/null
  a shell run-as $PKG cp /data/local/tmp/ouver-test.wav files/test.wav
  a shell input keyevent KEYCODE_WAKEUP; a shell wm dismiss-keyguard
  a shell am force-stop $PKG
  a logcat -c
  a shell am start -W -n $PKG/.ui.MainActivity >/dev/null
  # The app loads the caption model in the background when it opens; wait for that (at most 30 s).
  for _ in $(seq 1 30); do a logcat -d -s OuverStart:I | grep -q preload && break; sleep 1; done
  echo "== $(a logcat -d -s OuverStart:I | tr -d '\r' | grep -oE 'preload [0-9]+ ms' | head -1) (app open)"
  echo "== caption start timing (ms since the service was asked to start)"
  for i in $(seq 1 "$STARTS"); do
    a logcat -c
    # Started while the app is visible, as Android requires for a microphone service.
    a shell am start-foreground-service -n "$SVC" --es org.ouver.app.extra.LANGUAGE en-us --es org.ouver.app.extra.TEST_WAV test.wav >/dev/null
    for _ in $(seq 1 60); do a logcat -d -s StartTiming:I OuverStart:I | grep -q firstText && break; sleep 1; done
    lines="$(a logcat -d -s OuverStart:I | tr -d '\r' | grep -oE '(start|service|run|model|speakerModel|recognizer|micOpen|firstAudio|firstText|preload[A-Za-z]*) [0-9]+ ms' | tr '\n' ' ')"
    echo "start $i: $lines"
    echo "$lines" | grep -q "recognizer" || { echo "FAIL start $i never listened"; fails=$((fails + 1)); }
    a shell am stopservice -n "$SVC" >/dev/null 2>&1 || true
    sleep 3
  done
  a shell run-as $PKG rm -f files/test.wav
fi

[ "$fails" = 0 ] || { echo "FAIL $fails"; exit 1; }
echo "OK m09e"
