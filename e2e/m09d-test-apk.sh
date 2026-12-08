#!/usr/bin/env bash
# M09d Done when 6: the signed tester APK installs on an emulator and starts in Portuguese when the
# phone is set to Portuguese (Portugal).
# Boot, check and shutdown in one command, for the heavy-job wrapper:
#   node "<Shared knowledge>/scripts/run-exclusive.mjs" heavy -- bash e2e/m09d-test-apk.sh [apk]
# Default APK: production/ouver-0.1.0-beta.1-test.apk.
# The tester APK has another signing key than the debug builds, so the debug app must be uninstalled
# first. The emulator therefore runs with -read-only: every change (the uninstall, the locale) is
# thrown away on exit, and the speech model the other e2e scripts rely on stays installed.
# Uses AVD Medium_Phone on port 5580 only; never the TestEmulator (emulator-5560) or a real phone.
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
APK="${1:-$ROOT/production/ouver-0.1.0-beta.1-test.apk}"
PKG=org.ouver.app
# LANG_TAG=en-US is the planted fault: the check must then fail.
LANG_TAG="${LANG_TAG:-pt-PT}"
a() { "$ADB" -s "$SERIAL" "$@"; }

[ -f "$APK" ] || { echo "FAIL no APK at $APK"; exit 1; }
# A running emulator on this port would keep the uninstall; only a read-only one started here may.
"$ADB" devices | grep -q "^$SERIAL" && { echo "FAIL $SERIAL is already running; this check needs its own read-only start"; exit 1; }

. "$ROOT/e2e/start-emulator.sh"
. "$ROOT/e2e/stop-emulator.sh"
trap stop EXIT
FORCE_START=1 start_emulator -read-only

a uninstall "$PKG" >/dev/null 2>&1
a install "$APK" >/dev/null || { echo "FAIL install tester APK"; exit 1; }
# The language: Portuguese (Portugal). This Play Store image has no root and ignores the emulator's
# -change-locale, so the system language cannot be set from here (probed 2026-12-06). Android's
# per-app language gives the app the same pt-PT configuration that a Portuguese phone gives it, so
# the same resources (values-pt) are chosen.
a shell cmd locale set-app-locales "$PKG" --locales "$LANG_TAG"
locale="$(a shell cmd locale get-app-locales "$PKG" | tr -d '\r')"
echo "== app locale: $locale"
echo "$locale" | grep -q "$LANG_TAG" || { echo "FAIL could not set the language to $LANG_TAG"; exit 1; }
name="$(a shell dumpsys package "$PKG" | tr -d '\r' | grep -m1 versionName)"
echo "== installed: $name"
echo "$name" | grep -q "beta" || { echo "FAIL installed app is not the tester build"; exit 1; }
# Grant the runtime permissions, so no system dialog covers the app's first screen.
a shell pm grant "$PKG" android.permission.RECORD_AUDIO 2>/dev/null
a shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null

a shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
a shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
ui="$(a shell cat /sdcard/ui.xml | tr -d '\r')"
a shell dumpsys activity activities | tr -d '\r' | grep -m1 -E "topResumedActivity|mResumedActivity"
# The first screen (Captions) must show its Portuguese texts and none of their English versions.
# The phone layout's navigation shows only the current screen's label, so the labels are not counted.
pt=0; en=0
for w in "Transferir modelo" "As legendas aparecem aqui quando alguém fala." "Legendas"; do
  echo "$ui" | grep -q "text=\"$w\"" && pt=$((pt+1))
done
for w in "Download model" "Captions appear here when someone speaks." "Captions" "Trainer" "Settings"; do
  echo "$ui" | grep -q "text=\"$w\"" && en=$((en+1))
done
echo "== Portuguese texts: $pt of 3, English texts: $en"
echo "$ui" | grep -o 'text="[^"]\+"' | head -12
[ "$pt" -ge 2 ] && [ "$en" = 0 ] || { echo "FAIL the app did not start in Portuguese"; exit 1; }
echo "OK m09d tester APK installs and starts in Portuguese"
