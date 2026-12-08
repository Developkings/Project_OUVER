#!/usr/bin/env bash
# Makes tests/fixtures/voices/vectors.tsv: the speaker model's vector of every voice fixture sentence,
# as heard on the test emulator (tests/fixtures/README.md, "voices").
#
# Boots the test emulator, runs VoiceVectorsTest, pulls the table and shuts the emulator down, as one
# command for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash tests/tools/make-voice-vectors.sh
# Needs, built beforehand:
#   powershell -NoProfile -File tests/tools/make-voice-audio.ps1 -Out tests/fixtures/audio/voices
#   ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
set -u
AVD=Medium_Phone
PORT=5580
SERIAL=emulator-$PORT
SDK="${LOCALAPPDATA:-}/Android/Sdk"
ADB="$SDK/platform-tools/adb"
EMU="$SDK/emulator/emulator"
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
command -v cygpath >/dev/null && ROOT="$(cygpath -m "$ROOT")"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="$ROOT/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
OUT="$ROOT/tests/fixtures/voices/vectors.tsv"
PKG=org.ouver.app
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] && [ -f "$TEST_APK" ] || { echo "FAIL build the debug and test APKs first"; exit 1; }

started=0
if ! "$ADB" devices | grep -q "^$SERIAL"; then
  "$EMU" -avd "$AVD" -port "$PORT" -no-window -no-audio -no-boot-anim -no-snapshot-save >/dev/null 2>&1 &
  started=1
fi
stop() { [ "$started" = 1 ] && a emu kill >/dev/null 2>&1; }
trap stop EXIT

a wait-for-device
for _ in $(seq 1 180); do
  [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  sleep 2
done
[ "$(a shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || { echo "FAIL emulator did not boot"; exit 1; }

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }
a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
# am instrument, not connectedAndroidTest: the latter uninstalls the app and its models.
result="$(a shell am instrument -w -e class $PKG.speech.VoiceVectorsTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r')"
echo "$result" | tail -5
echo "$result" | grep -q "^OK (1 test)" || { echo "FAIL VoiceVectorsTest"; exit 1; }

mkdir -p "$(dirname "$OUT")"
tmp="$OUT.tmp"
a exec-out run-as $PKG cat files/voice-vectors.tsv > "$tmp" || { rm -f "$tmp"; echo "FAIL pull"; exit 1; }
[ -s "$tmp" ] || { rm -f "$tmp"; echo "FAIL empty table"; exit 1; }
mv "$tmp" "$OUT"
echo "OK wrote $OUT ($(wc -l < "$OUT") lines)"
