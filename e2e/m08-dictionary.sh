#!/usr/bin/env bash
# M08 Done when 2 and 3: the sound dictionary's store, matching and confirm-before-speaking
# (DictionaryStoreTest), with VoiceCaptionTest (voice routing changed) and SpeakKeysTest
# (SpeakController changed), then M01's screen-off e2e (CaptionService changed).
# Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m08-dictionary.sh
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
# CLASSES=... runs other test classes; SKIP_E2E=1 skips the screen-off e2e (for planted-fault runs).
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
PKG=org.ouver.app
CLASSES="${CLASSES:-$PKG.dictionary.DictionaryStoreTest,$PKG.voice.VoiceCaptionTest,$PKG.speak.SpeakKeysTest}"
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] && [ -f "$TEST_APK" ] || { echo "FAIL build the debug and test APKs first"; exit 1; }

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
trap stop EXIT
start_emulator

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }
a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
# am instrument, not connectedAndroidTest: the latter uninstalls the app and the speech model with it.
# All classes in one process, in the order given. SpeakKeysTest drops the app's own Speak controller
# (AppGraph.dropSpeakForTest), so VoiceCaptionTest running first no longer disturbs it (fixed in M09).
result="$(a shell am instrument -w -e class "$CLASSES" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r')"
echo "== $CLASSES"
echo "$result" | tail -12
# Every failing test and its first message line, which the tail above can cut off.
echo "$result" | grep -E -A1 "^[0-9]+\) "
echo "$result" | grep -q "^OK (" || { echo "FAIL instrumented tests"; exit 1; }
echo "OK instrumented tests"

[ "${SKIP_E2E:-0}" = 1 ] && exit 0
bash "$ROOT/e2e/m01-screen-off.sh" "$SERIAL" "${1:-120}" || { echo "FAIL m01-screen-off"; exit 1; }
echo "OK m08 dictionary, voice, speak and screen-off"
