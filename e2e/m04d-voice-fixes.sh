#!/usr/bin/env bash
# M04d Done when 1 and 5 on the emulator: M04c's voice tests (VoiceStoreTest, HistoryMigrationTest,
# VoiceEnrolTest, VoiceCaptionTest, which now holds the "no word of the wearer, partials included"
# test), then M01's screen-off e2e, because M04d changed CaptionService.
# Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m04d-voice-fixes.sh [seconds]
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
#   SKIP_E2E=1          skips the screen-off e2e (for checking that a planted fault makes a test fail).
#   ONLY="<Class> ..."  runs only those voice test classes (passed on to m04c-voices.sh).
set -u
AVD=Medium_Phone
PORT=5580
SERIAL=emulator-$PORT
SDK="${LOCALAPPDATA:-}/Android/Sdk"
ADB="$SDK/platform-tools/adb"
EMU="$SDK/emulator/emulator"
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
a() { "$ADB" -s "$SERIAL" "$@"; }

# Boot here and keep the emulator up for both scripts; m04c-voices.sh then neither starts nor stops it.
. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
trap stop EXIT
start_emulator

SKIP_E2E=1 bash "$ROOT/e2e/m04c-voices.sh" || { echo "FAIL m04c voice tests"; exit 1; }
[ "${SKIP_E2E:-0}" = 1 ] && { echo "OK m04d voice tests"; exit 0; }
bash "$ROOT/e2e/m01-screen-off.sh" "$SERIAL" "${1:-120}" || { echo "FAIL m01-screen-off"; exit 1; }
echo "OK m04d voice tests, screen-off"
