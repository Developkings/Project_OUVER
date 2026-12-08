# Shared shutdown for the e2e scripts. Source it after ADB, SERIAL, started and a() are set,
# then `trap stop EXIT`.
# On a failed run it first prints the emulator's crash buffer, since a "Process crashed" result
# names no failing test. Then it ends the emulator this script started and waits until it is gone:
# emu kill returns before the emulator exits, and a queued run could otherwise attach to an
# emulator that is still shutting down (the likely cause of the "Process crashed" runs in the
# M09 fix and M11 reviews). Nested scripts did not start the emulator, so they do neither.
stop() {
  local status=$?
  [ "$started" = 1 ] || return 0
  # adb logcat waits forever for a device that never came up, so read the buffer only from one
  # that adb lists (M13a-1: a failed boot hung here).
  if [ "$status" != 0 ] && "$ADB" devices | grep -q "^$SERIAL[[:space:]]*device"; then
    echo "== crash buffer"
    a logcat -d -b crash 2>/dev/null | tail -40
  fi
  a emu kill >/dev/null 2>&1
  for _ in $(seq 1 60); do "$ADB" devices | grep -q "^$SERIAL" || break; sleep 1; done
  # A boot that hung never answered adb, so emu kill could not reach it: end the process this
  # script started (start-emulator.sh sets EMU_PID), with its qemu child.
  if [ -n "${EMU_PID:-}" ] && kill -0 "$EMU_PID" 2>/dev/null; then
    local win
    win="$(cat "/proc/$EMU_PID/winpid" 2>/dev/null)"
    if [ -n "$win" ]; then MSYS_NO_PATHCONV=1 taskkill /PID "$win" /T /F >/dev/null 2>&1; else kill "$EMU_PID" 2>/dev/null; fi
  fi
}
