#!/usr/bin/env bash
# M06 Done when 2: captions from the board's recorded ADPCM stream through a fake peripheral, also
# with 5% of the blocks lost (BoardStreamCaptionTest), with M04a's DeviceLinkTest (DeviceManager
# changed), then M01's screen-off e2e (CaptionService changed).
# Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m06-board-audio.sh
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
CLASSES="${CLASSES:-$PKG.speech.BoardStreamCaptionTest,$PKG.device.DeviceLinkTest}"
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
echo "$result" | grep -q "^OK (" || { echo "FAIL instrumented tests"; exit 1; }
echo "OK instrumented tests"

[ "${SKIP_E2E:-0}" = 1 ] && exit 0
bash "$ROOT/e2e/m01-screen-off.sh" "$SERIAL" "${1:-120}" || { echo "FAIL m01-screen-off"; exit 1; }
echo "OK m06 board audio, device link and screen-off"
