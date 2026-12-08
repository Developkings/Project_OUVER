#!/usr/bin/env bash
# M04b Done when 3 and 5 on the emulator, then M04a's device test and M01's screen-off e2e again,
# because M04b changed CaptionService. Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m04b-features.sh
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
#   SKIP_E2E=1  runs only this milestone's tests (for checking that a planted fault makes them fail).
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

# run <label> <am instrument arguments...>: passes only on "OK (" with at least one test run.
run() {
  local label="$1"; shift
  local result
  result="$(a shell am instrument -w "$@" $RUNNER | tr -d '\r')"
  # The whole report on a failure (its stack traces), the summary otherwise.
  echo "$result" | grep -q "^OK ([1-9]" || { echo "$result"; echo "FAIL $label"; exit 1; }
  echo "$result" | tail -3
  echo "OK $label"
}

# The app must not be running between steps, so each step reads the file from a new process.
force_stop() {
  a shell am force-stop $PKG
  [ -z "$(a shell pidof $PKG | tr -d '\r')" ] || { echo "FAIL $PKG still running after force-stop"; exit 1; }
}

# Done when 3: silence, then speech, through the gate into Vosk.
run GateWavTest -e class $PKG.speech.GateWavTest
# The store's failure paths: damaged file, newer version, refused write, clear then add.
run HistoryStoreTest -e class $PKG.history.HistoryStoreTest

# Done when 5: written, app stopped, read back by a new process and cleared, stopped again, still empty.
force_stop
run "history write" -e step write -e class "$PKG.history.HistoryRestartTest#write"
force_stop
run "history read after restart, then clear" -e step read -e class "$PKG.history.HistoryRestartTest#readThenClear"
force_stop
run "history empty after restart" -e step empty -e class "$PKG.history.HistoryRestartTest#stillEmpty"

# App killed mid-write: the flood step writes without pause and is force-stopped after a few seconds.
force_stop
a shell am instrument -e step flood -e class "$PKG.history.HistoryRestartTest#writeUntilKilled" $RUNNER >/dev/null
sleep 6
force_stop
run "history usable after a kill mid-write" -e step afterKill -e class "$PKG.history.HistoryRestartTest#usableAfterKill"

# Relay with a chosen app that was uninstalled.
run FeatureSettingsTest -e class $PKG.settings.FeatureSettingsTest

[ "${SKIP_E2E:-0}" = 1 ] && exit 0
# M04a's device test and M01's screen-off e2e, on this same emulator.
bash "$ROOT/e2e/m04a-device-link.sh" "${1:-120}" || { echo "FAIL m04a-device-link"; exit 1; }
echo "OK m04b features, device link and screen-off"
