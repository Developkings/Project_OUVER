#!/usr/bin/env bash
# M01 Done when 4: captions continue with the screen off for 2 minutes.
#
# Emulator only, never the TestEmulator (emulator-5560) and never a real phone.
# Usage: e2e/m01-screen-off.sh <serial> [seconds]      e.g. e2e/m01-screen-off.sh emulator-5580 120
# Needs: the debug and test APKs built (./gradlew :app:assembleDebug :app:assembleDebugAndroidTest).
# If the English model is missing in the app, the script runs VoskWavTest, which installs it.
#
# Phase A plays the speech fixture, looped at real-time speed, through the debug build's test audio
# source, because the emulator's microphone hears nothing. With the screen off, the number of final
# captions and the audio time must keep growing.
# Phase B uses the real microphone path: with the screen off, Android must keep the app's recording
# active and not silenced (dumpsys audio).
set -u
SERIAL="${1:?serial, e.g. emulator-5580}"
SECONDS_OFF="${2:-120}"
[ "$SERIAL" = "emulator-5560" ] && { echo "FAIL refusing to run on the TestEmulator"; exit 2; }
case "$SERIAL" in emulator-*) ;; *) echo "FAIL emulators only"; exit 2;; esac

ADB="${LOCALAPPDATA:-}/Android/Sdk/platform-tools/adb"
[ -x "$ADB" ] || ADB=adb
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# Path conversion is off for the device paths, so local paths are handed to adb in Windows form.
command -v cygpath >/dev/null && ROOT="$(cygpath -m "$ROOT")"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="$ROOT/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
WAV="$ROOT/tests/fixtures/audio/10001-90210-01803.wav"
PKG=org.ouver.app
SVC=$PKG/.service.CaptionService
a() { "$ADB" -s "$SERIAL" "$@"; }
status() { a shell dumpsys activity service "$SVC" | grep -o 'ouver-captions.*' | tr -d '\r'; }
field() { echo "$1" | grep -o "$2=[^ ]*" | cut -d= -f2; }
fails=0
fail() { echo "FAIL $*"; fails=$((fails + 1)); }

[ -f "$APK" ] || { echo "FAIL build the debug APK first"; exit 1; }
a install -r "$APK" >/dev/null || { echo "FAIL install"; exit 1; }
a shell pm grant $PKG android.permission.RECORD_AUDIO
a shell pm grant $PKG android.permission.POST_NOTIFICATIONS
if ! a shell run-as $PKG test -f files/models/en-us/.installed; then
  # connectedDebugAndroidTest uninstalls the app and its model, so install the model through
  # VoskWavTest, which downloads it with the app's checked installer.
  [ -f "$TEST_APK" ] || { echo "FAIL English model missing; build the test APK (./gradlew :app:assembleDebugAndroidTest)"; exit 1; }
  a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
  a shell am instrument -w -e class org.ouver.app.speech.VoskWavTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r' | grep -q '^OK' \
    || { echo "FAIL VoskWavTest could not install the English model"; exit 1; }
fi
a push "$WAV" /data/local/tmp/ouver-test.wav >/dev/null
a shell run-as $PKG cp /data/local/tmp/ouver-test.wav files/test.wav

run_phase() { # $1 = name, $2.. = extra service arguments
  local name="$1"; shift
  a shell svc power stayon false
  a shell input keyevent KEYCODE_WAKEUP; a shell wm dismiss-keyguard
  a shell am start -W -n $PKG/.ui.MainActivity >/dev/null
  sleep 2
  # Started while the app is visible, as Android requires for a microphone service.
  a shell am start-foreground-service -n "$SVC" --es org.ouver.app.extra.LANGUAGE en-us "$@" >/dev/null
  for _ in $(seq 1 60); do [ "$(field "$(status)" phase)" = LISTENING ] && break; sleep 1; done
  sleep 10
  local before; before="$(status)"
  echo "[$name] screen on : $before"
  a shell input keyevent KEYCODE_SLEEP
  sleep 3
  [ "$(a shell dumpsys power | grep -o 'mWakefulness=[A-Za-z]*' | tr -d '\r')" = "mWakefulness=Asleep" ] || fail "[$name] screen did not turn off"
  local t=0 last="$before"
  while [ $t -lt "$SECONDS_OFF" ]; do
    sleep 30; t=$((t + 30))
    last="$(status)"
    echo "[$name] screen off ${t}s: $last"
    if [ "$name" = mic ]; then
      local rec; rec="$(a shell dumpsys audio | tr -d '\r' | grep -E "pack:$PKG|package:$PKG|$PKG" | grep -iE 'silenced' | head -1)"
      echo "[$name]   audio: ${rec:-no recording of $PKG listed}"
      echo "$rec" | grep -qiE 'silenced:true|silenced=true' && fail "[mic] recording silenced at ${t}s"
      [ -z "$rec" ] && fail "[mic] no active recording at ${t}s"
    fi
  done
  [ "$(field "$last" phase)" = LISTENING ] || fail "[$name] not listening after ${SECONDS_OFF}s off: $last"
  if [ "$name" = wav ]; then
    local f0 f1 m0 m1
    f0=$(field "$before" finals); f1=$(field "$last" finals)
    m0=$(field "$before" audioMs); m1=$(field "$last" audioMs)
    [ "${f1:-0}" -gt "${f0:-0}" ] || fail "[wav] no new captions with the screen off ($f0 -> $f1)"
    # Audio is paced at real time, so its clock must advance by most of the time the screen was off.
    [ $(( ${m1:-0} - ${m0:-0} )) -ge $(( SECONDS_OFF * 1000 * 8 / 10 )) ] || fail "[wav] audio time advanced only $(( ${m1:-0} - ${m0:-0} )) ms"
  fi
  a shell input keyevent KEYCODE_WAKEUP; a shell wm dismiss-keyguard
  # Already stopped is fine: the service ends by itself when its audio runs out.
  a shell am stopservice -n "$SVC" >/dev/null 2>&1 || true
  sleep 2
}

run_phase wav --es org.ouver.app.extra.TEST_WAV test.wav
run_phase mic
a shell run-as $PKG rm -f files/test.wav
a shell rm -f /data/local/tmp/ouver-test.wav
if [ $fails -eq 0 ]; then echo "PASS captions continued for ${SECONDS_OFF}s with the screen off"; else echo "$fails failure(s)"; fi
exit $fails
