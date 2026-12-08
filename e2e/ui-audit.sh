#!/usr/bin/env bash
# M13a UI audit: runs UiAuditTest (every scene, six languages) at the 4 sizes and two font scales,
# and pulls its findings and screenshots.
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/ui-audit.sh [out dir]
# Needs, built beforehand: ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
#
# Options (environment):
#   SIZES="phone phone-land tablet tablet-land"   which sizes
#   FONTS="1.0"                                    which system font scales (the app pins text at 1.0)
#   ONLY=a,b                                       only these scenes (a fix's reach list)
#   LOCALES=en,pt-PT,...                           languages (default all six)
#   CAPTURE=en|all|none                            passed to the test (default: en at font 1.0)
# Out dir (default build/ui-audit): findings/*.tsv, shots/<scene>-<size>.png (English, font 1.0),
# findings-shots/ (scenes with text findings in other languages or fonts), summary.txt.
# ends/ (each scene scrolled to the end of its lists, for the nav-bar check, M13a-3).
#
# Sizes are set on the one emulator, so every size runs in the same boot: `wm size` and `wm density`
# give the window in dp (phone 360x800, tablet 800x1280), and landscape is a real rotation
# (user_rotation), so the navigation bar moves to the side as on a phone. The status bar runs in
# demo mode (fixed clock, full battery, no notifications) so shots are steady for the pixel diff.
# Everything is reset on exit, as these settings live on the emulator's data disk.
set -u
# A full audit runs once per milestone; after it, only a fix's reach list is re-checked (global
# CLAUDE.md). M13a-4b started two full runs of about 50 minutes where 33 scenes were enough, so a run
# with no ONLY needs FULL=1, the marker for the one planned full run.
if [ -z "${ONLY:-}" ] && [ "${FULL:-}" != 1 ]; then
  echo "Refused: no ONLY=<scenes>. Re-check only the scenes a fix can reach; FULL=1 only for the milestone's one planned full run." >&2
  exit 2
fi
AVD=Medium_Phone
PORT=5580
SERIAL=emulator-$PORT
SDK="${LOCALAPPDATA:-}/Android/Sdk"
ADB="$SDK/platform-tools/adb"
EMU="$SDK/emulator/emulator"
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
command -v cygpath >/dev/null && ROOT="$(cygpath -m "$ROOT")"
OUT="${1:-$ROOT/build/ui-audit}"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="$ROOT/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
PKG=org.ouver.app
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
SIZES="${SIZES:-phone phone-land tablet tablet-land}"
FONTS="${FONTS:-1.0}"
TAR="${SYSTEMROOT:-C:/Windows}/System32/tar.exe"
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] && [ -f "$TEST_APK" ] || { echo "FAIL build the debug and test APKs first"; exit 1; }

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
reset_device() {
  [ "$started" = 1 ] || "$ADB" devices | grep -q "^$SERIAL[[:space:]]*device" || return 0
  a shell wm size reset; a shell wm density reset
  a shell settings put system font_scale 1.0
  a shell wm user-rotation free
  a shell wm fixed-to-user-rotation default
  a shell settings put system user_rotation 0
  a shell am broadcast -a com.android.systemui.demo -e command exit >/dev/null
} >/dev/null 2>&1
trap 'status=$?; reset_device; (exit $status); stop' EXIT
start_emulator

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }
a install -r "$TEST_APK" >/dev/null || { echo "FAIL install test APK"; exit 1; }
a shell svc power stayon true
a shell input keyevent KEYCODE_WAKEUP
a shell wm dismiss-keyguard
for s in window_animation_scale transition_animation_scale animator_duration_scale; do a shell settings put global $s 0; done
a shell settings put system accelerometer_rotation 0
# Without this the phone launcher's portrait request wins over the user rotation (API 36).
a shell wm fixed-to-user-rotation enabled
a shell settings put global sysui_demo_allowed 1
demo() { a shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
# Demo mode ends when wm size, density or the font scale changes (SystemUI restarts its views), so
# it is set again before every run: the first full run's later sizes showed the real clock and
# notification icons, and the pixel diff saw them as changes (M13a-1).
demo_on() {
  demo enter
  demo clock -e hhmm 1200
  demo battery -e level 100 -e plugged false
  demo network -e wifi show -e level 4 -e fully true -e mobile hide -e airplane hide
  demo notifications -e visible false
  demo status -e volume hide -e bluetooth hide -e location hide -e alarm hide -e sync hide -e tty hide -e eri hide -e mute hide -e speakerphone hide -e managed_profile hide
  sleep 2
}

# The rotation is locked with `wm user-rotation`, with fixed-to-user-rotation on (set above): the
# user_rotation setting alone lost to the phone launcher's portrait request, so phone-land ran in
# portrait in the first full run (M13a-1). This waits for the turn, and the test checks it too.
set_size() {
  local rot=0
  case "$1" in
    phone) a shell wm size 1080x2400; a shell wm density 480 ;;
    phone-land) a shell wm size 1080x2400; a shell wm density 480; rot=1 ;;
    tablet) a shell wm size 1600x2560; a shell wm density 320 ;;
    tablet-land) a shell wm size 1600x2560; a shell wm density 320; rot=1 ;;
    *) echo "FAIL unknown size $1"; exit 1 ;;
  esac
  a shell wm user-rotation lock $rot
  for _ in $(seq 1 10); do
    a shell dumpsys window displays | tr -d '\r' | grep -q "mCurrentRotation=ROTATION_$((rot * 90))" && return 0
    sleep 1
  done
  echo "FAIL $1: the display did not turn to rotation $rot"; exit 1
}

rm -rf "$OUT/findings" "$OUT/shots" "$OUT/findings-shots" "$OUT/pull" "$OUT/ends"
mkdir -p "$OUT/findings" "$OUT/shots" "$OUT/findings-shots" "$OUT/pull" "$OUT/ends"
: > "$OUT/summary.txt"
fails=0

# The planted faults first: if a check cannot fail, the run below proves nothing.
plant="$(a shell am instrument -w -e class "$PKG.ui.UiAuditTest#plantedFaultsAreCaught" "$RUNNER" | tr -d '\r')"
# Right after a cold boot the emulator can be short of memory: the first start of the app took 28 s
# and Android killed it as an ANR ("failed to complete startup", M13a-5). One more try after a pause;
# a real crash fails again.
if echo "$plant" | grep -q "Process crashed"; then
  echo "== first start was killed; trying once more"
  sleep 15
  plant="$(a shell am instrument -w -e class "$PKG.ui.UiAuditTest#plantedFaultsAreCaught" "$RUNNER" | tr -d '\r')"
fi
if echo "$plant" | grep -q "^OK ("; then echo "== planted faults caught" | tee -a "$OUT/summary.txt"
else echo "$plant" | tail -15; a logcat -d -s UiAudit:I | tail -30; echo "FAIL planted faults not caught"; exit 1; fi
a logcat -c

for size in $SIZES; do
  set_size "$size"
  for font in $FONTS; do
    a shell settings put system font_scale "$font"
    demo_on
    a shell run-as $PKG rm -rf files/ui-audit
    extra=()
    [ -n "${ONLY:-}" ] && extra+=(-e only "$ONLY")
    [ -n "${LOCALES:-}" ] && extra+=(-e locales "$LOCALES")
    [ -n "${CAPTURE:-}" ] && extra+=(-e capture "$CAPTURE")
    t0=$SECONDS
    result="$(a shell am instrument -w -e class "$PKG.ui.UiAuditTest#audit" -e size "$size" "${extra[@]}" "$RUNNER" | tr -d '\r')"
    covered="$(a logcat -d -s UiAudit:I | tr -d '\r' | grep -o 'covered.*' | tail -1)"
    a logcat -c
    # Pull what the run wrote: run-as reads the app's own folder, tar keeps the tree.
    a exec-out run-as $PKG tar cf - files/ui-audit > "$OUT/pull/$size-$font.tar" 2>/dev/null
    (cd "$OUT/pull" && "$TAR" xf "$size-$font.tar") || true
    cp "$OUT/pull/files/ui-audit/"findings-*.tsv "$OUT/findings/" 2>/dev/null
    cp "$OUT/pull/files/ui-audit/shots/"*.png "$OUT/shots/" 2>/dev/null
    cp "$OUT/pull/files/ui-audit/findings/"*.png "$OUT/findings-shots/" 2>/dev/null
    cp "$OUT/pull/files/ui-audit/ends/"*.png "$OUT/ends/" 2>/dev/null
    rm -rf "$OUT/pull/files"
    n="$(cat "$OUT/findings/findings-$size-f$font.tsv" 2>/dev/null | wc -l)"
    line="== $size font $font: ${covered:-no coverage line} ($((SECONDS - t0)) s), $n findings"
    echo "$line" | tee -a "$OUT/summary.txt"
    # The findings file grows scene by scene, so only the coverage line, logged at the end, shows the run finished.
    # Without it the run crashed or timed out: a failure, with the scenes it reached kept in the file.
    if [ -z "$covered" ]; then
      echo "$result" | tail -15
      echo "FAIL $size font $font: no coverage line (the test did not finish; $n findings saved up to the stop)"; fails=$((fails + 1))
    fi
    echo "$result" | grep -q "scenes that could not be shown" && { echo "FAIL $size font $font: scenes not shown"; fails=$((fails + 1)); }
  done
done
rm -rf "$OUT/pull"
echo "== shots: $(ls "$OUT/shots" | wc -l), findings shots: $(ls "$OUT/findings-shots" | wc -l)" | tee -a "$OUT/summary.txt"
[ "$fails" = 0 ] || { echo "FAIL $fails runs incomplete"; exit 1; }
echo "OK ui-audit ran (findings are listed, not failures of the run)"
