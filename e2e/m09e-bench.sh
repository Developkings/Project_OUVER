#!/usr/bin/env bash
# M09e Done when 4 (first half): the captions model bench runs on the emulator with a small test clip.
# It installs the debug APK, copies the Nemotron model files into the app's files folder (once;
# they stay on the emulator's data partition until the app is uninstalled), starts the bench with every clip (the pt-PT test
# clip and the user's «ma» and «na» takes), waits for files/bench/done and prints the report.
# The Vosk Portuguese model is installed by the bench itself through the app's checked installer.
# Boot, run and shutdown in one command, for the heavy-job wrapper:
#   NEMOTRON_DIR=<folder with encoder.int8.onnx, decoder.int8.onnx, joiner.int8.onnx, tokens.txt> \
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m09e-bench.sh
# Needs, built beforehand: ./gradlew :app:assembleDebug
# Uses AVD Medium_Phone on port 5580 only, with 4 GB of memory (the model alone is about 650 MB);
# never the TestEmulator (emulator-5560) or a real phone.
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
PKG=org.ouver.app
DEST=files/nemotron # relative to the app's data folder, for run-as
FILES="encoder.int8.onnx decoder.int8.onnx joiner.int8.onnx tokens.txt"
WAIT_S="${WAIT_S:-900}"
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] || { echo "FAIL build the debug APK first"; exit 1; }
[ -n "${NEMOTRON_DIR:-}" ] || { echo "FAIL set NEMOTRON_DIR to the unpacked model folder"; exit 1; }
for f in $FILES; do [ -s "$NEMOTRON_DIR/$f" ] || { echo "FAIL $NEMOTRON_DIR/$f missing"; exit 1; }; done

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
# emu kill is abrupt: files written shortly before it come back empty after the next boot (measured:
# the Vosk model and three Nemotron files at 0 bytes). Flush them to disk first.
trap 'status=$?; a shell sync >/dev/null 2>&1; (exit $status); stop' EXIT
start_emulator -memory 4096
echo "== emulator memory: $(a shell grep MemTotal /proc/meminfo | tr -d '\r')"

a install -r "$APK" >/dev/null || { echo "FAIL install app"; exit 1; }

# The model is copied only when a file is missing or its size differs: pushed to /data/local/tmp,
# then copied by the app's own user into its files folder (run-as, debug builds only), then the
# temporary copy is removed.
a shell run-as $PKG mkdir -p "$DEST"
for f in $FILES; do
  want=$(stat -c %s "$NEMOTRON_DIR/$f")
  have=$(a shell run-as $PKG stat -c %s "$DEST/$f" 2>/dev/null | tr -d '\r')
  if [ "$have" != "$want" ]; then
    echo "== copying $f ($want bytes)"
    a push "$NEMOTRON_DIR/$f" "/data/local/tmp/$f" >/dev/null || { echo "FAIL push $f"; exit 1; }
    a shell run-as $PKG cp "/data/local/tmp/$f" "$DEST/$f" || { echo "FAIL copy $f into the app"; exit 1; }
    a shell rm -f "/data/local/tmp/$f"
  fi
done
a shell sync
# The copy from the first try (shared storage, which the app cannot read) is removed.
a shell rm -rf /sdcard/Android/data/$PKG/files/nemotron
# A Vosk model left empty by an earlier unsynced shutdown is removed, so the bench installs it again.
if [ "$(a shell run-as $PKG stat -c %s files/models/pt/final.mdl 2>/dev/null | tr -d '\r')" = 0 ]; then
  echo "== removing an empty Vosk Portuguese model"
  a shell run-as $PKG rm -rf files/models/pt
fi

a shell input keyevent KEYCODE_WAKEUP; a shell wm dismiss-keyguard
a shell am force-stop $PKG
a shell run-as $PKG rm -rf files/bench
a logcat -c
a shell am start -W -n $PKG/.bench.BenchActivity --es org.ouver.app.bench.RUN all >/dev/null
done_=""
for _ in $(seq 1 "$WAIT_S"); do
  done_="$(a shell run-as $PKG cat files/bench/done 2>/dev/null | tr -d '\r')"
  [ -n "$done_" ] && break
  a shell pidof $PKG >/dev/null || { echo "FAIL the app is no longer running"; break; }
  sleep 1
done
echo "== report"
a shell run-as $PKG cat files/bench/report.txt 2>/dev/null | tr -d '\r'
if [ "$done_" != ok ]; then
  echo "== crash buffer"; a logcat -d -b crash | tr -d '\r' | tail -30
  echo "FAIL bench did not finish cleanly (done: ${done_:-none})"
  exit 1
fi
lines="$(a shell run-as $PKG cat files/bench/report.txt | tr -d '\r')"
for clip in tugao-pt-pt-sentence.wav; do
  [ "$(echo "$lines" | grep -c "^clip"$'\t'"$clip"$'\t')" = 2 ] || { echo "FAIL $clip not read by both models"; exit 1; }
done
echo "OK m09e bench"
