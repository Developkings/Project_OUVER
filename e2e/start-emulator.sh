# Shared start for the e2e scripts. Source it after ADB, EMU, AVD, PORT, SERIAL and a() are set,
# then source stop-emulator.sh, `trap stop EXIT`, and call `start_emulator [extra emulator args]`.
#
# Why it exists (M13a-1): Medium_Phone's saved `default_boot` snapshot stopped loading (virtio-snd
# state mismatch, then a WHPX exit), and every script then hung at `adb wait-for-device` with no
# limit (21 minutes in M12-a). So every start is a cold boot (`-no-snapshot`: no snapshot is loaded
# or saved), and the whole wait has a limit: BOOT_TIMEOUT seconds (default 300), after which the
# script fails with a message. It also fails at once if the emulator process exits during the boot
# (a wrong AVD name, a port in use).
#
# FORCE_START=1 starts an emulator even when SERIAL already answers (a script that needs its own
# start, such as a read-only one); otherwise an emulator already running on SERIAL is reused and
# `started` stays 0, so stop() leaves it running.
started=0
EMU_PID=
BOOT_TIMEOUT="${BOOT_TIMEOUT:-300}"

start_emulator() {
  if [ "${FORCE_START:-0}" != 1 ] && "$ADB" devices | grep -q "^$SERIAL"; then
    return 0
  fi
  "$EMU" -avd "$AVD" -port "$PORT" -no-snapshot -no-window -no-audio -no-boot-anim "$@" >/dev/null 2>&1 &
  EMU_PID=$!
  started=1
  local t0=$SECONDS
  while :; do
    if [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
      echo "== emulator $AVD on $SERIAL booted in $((SECONDS - t0)) s (cold boot)"
      return 0
    fi
    if ! kill -0 "$EMU_PID" 2>/dev/null; then
      echo "FAIL emulator $AVD exited during boot after $((SECONDS - t0)) s (check the AVD name and port $PORT)"
      exit 1
    fi
    if [ $((SECONDS - t0)) -ge "$BOOT_TIMEOUT" ]; then
      echo "FAIL emulator $AVD did not boot on $SERIAL within $BOOT_TIMEOUT s"
      exit 1
    fi
    sleep 2
  done
}
