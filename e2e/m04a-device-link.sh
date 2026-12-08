#!/usr/bin/env bash
# M04a Done when 2: the device layer against the fake peripheral (DeviceLinkTest), then M01's
# screen-off e2e again, because M04a changed the manifest. Boot, tests and shutdown in one command,
# for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m04a-device-link.sh
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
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
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] && [ -f "$TEST_APK" ] || { echo "FAIL build the debug and test APKs first"; exit 1; }

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
trap stop EXIT
start_emulator

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }
a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
# am instrument, not connectedAndroidTest: the latter uninstalls the app and the speech model with it,
# which the screen-off e2e below needs.
result="$(a shell am instrument -w -e class $PKG.device.DeviceLinkTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r')"
echo "$result" | tail -25
echo "$result" | grep -q "^OK (" || { echo "FAIL DeviceLinkTest"; exit 1; }
echo "OK DeviceLinkTest"

# SKIP_E2E=1 runs DeviceLinkTest alone, for checking that a planted fault makes it fail.
[ "${SKIP_E2E:-0}" = 1 ] && exit 0
bash "$ROOT/e2e/m01-screen-off.sh" "$SERIAL" "${1:-120}" || { echo "FAIL m01-screen-off"; exit 1; }
echo "OK m04a device link and screen-off"
