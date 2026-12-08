#!/usr/bin/env bash
# M09a Done when 3 and 4: the speech trainer's phase-2 paths on a device (TrainerControllerTest):
# the app closed mid-exercise, and the microphone busy or refused, with recorded takes as the microphone.
# Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m09a-trainer.sh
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
CLASSES="${CLASSES:-$PKG.trainer.TrainerControllerTest}"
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
# Every failing test and its first message line, which the tail above can cut off.
echo "$result" | grep -E -A1 "^[0-9]+\) "
# How long one attempt's analysis takes on this device (logged by aWholeTakeGivesAResult).
a logcat -d -s TrainerControllerTest:I | tr -d '\r' | grep -E "analysis|result" | tail -2
echo "$result" | grep -q "^OK (" || { echo "FAIL instrumented tests"; exit 1; }
echo "OK m09a trainer"
