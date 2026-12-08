#!/usr/bin/env bash
# M12d Done when 1, 2, 3, 4, 6 and 7: the Languages page (download, cancel, failed check, delete, in-use
# rule), the English lgraph model, the app language, the captions globe, long captions and full screen,
# with the earlier tests of code M12d changed: AboutSupporterTest (settings screen), DataCopyTest and
# DataCopyControllerTest (the data copy now holds the new settings).
# Boot, tests and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m12d-languages.sh
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
# CLASSES=... runs other test classes. CUTOUT=0 skips the tall-cutout pass.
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
DEFAULT="$PKG.ui.LongCaptionTest,$PKG.model.LanguagesPageTest,$PKG.model.ModelChoiceTest,$PKG.settings.AppLanguageTest"
DEFAULT="$DEFAULT,$PKG.ui.CaptionsGlobeTest,$PKG.ui.FullScreenTest"
DEFAULT="$DEFAULT,$PKG.ui.AboutSupporterTest,$PKG.datacopy.DataCopyTest,$PKG.datacopy.DataCopyControllerTest"
CLASSES="${CLASSES:-$DEFAULT}"
CUTOUT="${CUTOUT:-1}"
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] && [ -f "$TEST_APK" ] || { echo "FAIL build the debug and test APKs first"; exit 1; }

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
trap 'a shell cmd overlay disable com.android.internal.display.cutout.emulation.tall >/dev/null 2>&1; stop' EXIT
start_emulator

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }
a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
a shell pm grant $PKG android.permission.RECORD_AUDIO >/dev/null 2>&1
a shell pm grant $PKG android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
# Devices asks for Bluetooth on opening; a system prompt would take the focus from the full-screen checks.
a shell pm grant $PKG android.permission.BLUETOOTH_SCAN >/dev/null 2>&1
a shell pm grant $PKG android.permission.BLUETOOTH_CONNECT >/dev/null 2>&1
a shell svc power stayon true >/dev/null 2>&1
a shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
a shell wm dismiss-keyguard >/dev/null 2>&1
# Android's one-time "Viewing full screen" note (ImmersiveModeConfirmation) took the focus and the Back key
# in M13a-2, and its button was not always found to close it. Marking it as seen keeps it from showing.
a shell settings put secure immersive_mode_confirmations confirmed >/dev/null 2>&1
# A cold boot can leave System UI's "isn't responding" popup over the app (M13a-2b try 1); this setting
# stops the system from showing such error popups at all.
a shell settings put global hide_error_dialogs 1 >/dev/null 2>&1

fail=0
# run <label> <classes> [extra am args...]
run() {
  local label="$1" classes="$2"; shift 2
  # am instrument, not connectedAndroidTest: the latter uninstalls the app and the speech model with it.
  local result
  result="$(a shell am instrument -w -e class "$classes" "$@" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r')"
  echo "== $label: $classes"
  echo "$result" | tail -12
  # Every failing test and its first message lines, which the tail above can cut off.
  echo "$result" | grep -E -A3 "^[0-9]+\) "
  if ! echo "$result" | grep -q "^OK ("; then
    echo "$result" | grep -q "Process crashed" && a logcat -d -b crash | tail -40
    echo "FAIL $label"; fail=1
  fi
}

run "main" "$CLASSES"

# Done when 7, cutout part: the same full-screen test with a tall display cutout, so a control placed
# under it would be found by its bounds check.
if [ "$CUTOUT" = 1 ] && echo "$CLASSES" | grep -q FullScreenTest; then
  a shell cmd overlay enable com.android.internal.display.cutout.emulation.tall >/dev/null 2>&1
  sleep 3
  if a shell dumpsys display | tr -d '\r' | grep -q "cutout"; then
    run "cutout" "$PKG.ui.FullScreenTest" -e cutout tall
  else
    echo "FAIL the tall cutout overlay did not apply"; fail=1
  fi
  a shell cmd overlay disable com.android.internal.display.cutout.emulation.tall >/dev/null 2>&1
fi

[ "$fail" = 0 ] || { echo "FAIL m12d"; exit 1; }
echo "OK m12d languages tests"
