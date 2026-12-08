#!/usr/bin/env bash
# Proves the shared emulator start (start-emulator.sh) fails with a message instead of hanging.
# Planted faults, each must end in FAIL within its limit and leave no emulator running:
#   bad-avd   an AVD name that does not exist: the emulator exits, the start fails at once.
#   bad-port  the emulator boots on PORT 5580 but the script waits on another serial (5590),
#             which never answers: the start fails when BOOT_TIMEOUT (60 s here) runs out.
# Heavy (it boots an emulator), so run it only through the shared lock:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/check-start-emulator.sh
# Never uses emulator-5560 (TestEmulator).
set -u
SDK="${LOCALAPPDATA:-}/Android/Sdk"
ADB="$SDK/platform-tools/adb"
EMU="$SDK/emulator/emulator"
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
fails=0

# One planted case in a subshell, so its exit and trap stay inside it.
plant() {
  local name=$1 avd=$2 port=$3 serial=$4 limit=$5 t0=$SECONDS out
  out="$(
    AVD=$avd PORT=$port SERIAL=$serial BOOT_TIMEOUT=$limit
    a() { "$ADB" -s "$SERIAL" "$@"; }
    . "$ROOT/e2e/start-emulator.sh"
    . "$ROOT/e2e/stop-emulator.sh"
    trap stop EXIT
    start_emulator
    echo "UNEXPECTED boot"
  )"
  local took=$((SECONDS - t0))
  echo "[$name] ${took} s: $out" | grep -v "crash buffer"
  echo "$out" | grep -q "^FAIL" || { echo "[$name] did not fail"; fails=$((fails + 1)); }
  [ "$took" -le $((limit + 90)) ] || { echo "[$name] took longer than its limit"; fails=$((fails + 1)); }
  sleep 3
  if "$ADB" devices | grep -q "^emulator-$port"; then echo "[$name] emulator left running"; fails=$((fails + 1)); fi
}

plant bad-avd No_Such_Avd 5580 emulator-5580 60
plant bad-port Medium_Phone 5580 emulator-5590 60
[ "$fails" = 0 ] && echo "OK start-emulator fails within its limit" || { echo "FAIL $fails"; exit 1; }
