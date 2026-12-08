#!/usr/bin/env bash
# M11 Done when 1 and 2: the data copy's save, check, load, safety copies and failure paths
# (DataCopyTest) and the Data copy page's actions (DataCopyControllerTest), with the earlier tests of the stores M11 changed: history (HistoryStoreTest,
# HistoryMigrationTest), voices (VoiceStoreTest), learned words (SpeakKeysTest), dictionary
# (DictionaryStoreTest), feature settings (FeatureSettingsTest) and the trainer (TrainerControllerTest).
# Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m11-datacopy.sh
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
# CLASSES=... runs other test classes.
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
DEFAULT="$PKG.datacopy.DataCopyTest,$PKG.datacopy.DataCopyControllerTest,$PKG.history.HistoryStoreTest,$PKG.history.HistoryMigrationTest,$PKG.voice.VoiceStoreTest"
DEFAULT="$DEFAULT,$PKG.speak.SpeakKeysTest,$PKG.dictionary.DictionaryStoreTest,$PKG.settings.FeatureSettingsTest,$PKG.trainer.TrainerControllerTest"
CLASSES="${CLASSES:-$DEFAULT}"
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] && [ -f "$TEST_APK" ] || { echo "FAIL build the debug and test APKs first"; exit 1; }

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
trap stop EXIT
start_emulator

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }
a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
# am instrument, not connectedAndroidTest: the latter uninstalls the app and the speech model with it.
result="$(a shell am instrument -w -e class "$CLASSES" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r')"
echo "== $CLASSES"
echo "$result" | tail -12
# Every failing test and its first message lines, which the tail above can cut off.
echo "$result" | grep -E -A3 "^[0-9]+\) "
if ! echo "$result" | grep -q "^OK ("; then
  # A crashed process prints no failing test above; the crash log names it.
  echo "$result" | grep -q "Process crashed" && a logcat -d -b crash | tail -40
  echo "FAIL instrumented tests"; exit 1
fi
echo "OK m11 data copy and store tests"
