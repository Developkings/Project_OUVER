#!/usr/bin/env bash
# M07a Done when 2 on the emulator: keys from a fake keyboard become the text a fake voice says, plus
# the failure paths (no voice, failed or slow speech, damaged word list, refused word store). Then
# M01's screen-off e2e again, because M07a changed the manifest (text-to-speech engine query).
# Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m07a-speak.sh
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
#   SKIP_E2E=1   runs only this milestone's tests (for checking that a planted fault makes them fail).
#   CLASS=<name> runs that test class of org.ouver.app.speak, or "<name>#<method>" for one test.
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
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] && [ -f "$TEST_APK" ] || { echo "FAIL build the debug and test APKs first"; exit 1; }

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
trap stop EXIT
start_emulator

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }
a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
a shell input keyevent KEYCODE_WAKEUP
a shell wm dismiss-keyguard >/dev/null 2>&1
a shell svc power stayon true

# run <label> <am instrument arguments...>: passes only on "OK (" with at least one test run.
# am instrument, not connectedAndroidTest: the latter uninstalls the app and its models.
run() {
  local label="$1"; shift
  local result
  result="$(a shell am instrument -w "$@" $RUNNER | tr -d '\r')"
  echo "$result" | grep -q "^OK ([1-9]" || { echo "$result"; echo "FAIL $label"; exit 1; }
  echo "$result" | tail -3
  echo "OK $label"
}

run "${CLASS:-SpeakKeysTest}" -e class "$PKG.speak.${CLASS:-SpeakKeysTest}"

a shell svc power stayon false
[ "${SKIP_E2E:-0}" = 1 ] && exit 0
bash "$ROOT/e2e/m01-screen-off.sh" "$SERIAL" "${1:-120}" || { echo "FAIL m01-screen-off"; exit 1; }
echo "OK m07a speak, screen-off"
