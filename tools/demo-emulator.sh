#!/usr/bin/env bash
# Opens the OmniPay demo phone in a window, with the PC microphone connected.
# Installs the APK from dist/ (or your own debug build) and starts the app. Safe to run again while the phone is open.
# --reset   start clean: ৳12,450.75, Bangla, no past activity
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ADB="$SDK/platform-tools/adb"
APK="$ROOT/dist/OmniPay-0.1.0-mvp-team.apk"
[ -f "$APK" ] || APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
[ -f "$APK" ] || { echo "No APK found. Run ./gradlew assembleDebug first."; exit 1; }
PKG=com.jumergeconflict.omnipay
LOG="${XDG_RUNTIME_DIR:-/tmp}/omnipay-emulator.log"

if ! "$ADB" devices | grep -q '^emulator-5554'; then
  "$ROOT/tools/meet-audio.sh" on
  PULSE_SINK=omnipay_phone setsid nohup "$SDK/emulator/emulator" -avd omnipay -port 5554 \
    -gpu host -allow-host-audio -no-snapshot -no-boot-anim >"$LOG" 2>&1 </dev/null &
fi
echo "Waiting for the phone to boot..."
timeout 60 "$ADB" -s emulator-5554 wait-for-device
for _ in $(seq 90); do
  [ "$("$ADB" -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  sleep 2
done
# Unlock with the demo PIN. Shared storage (the gallery) only mounts after the first unlock.
if "$ADB" -s emulator-5554 shell dumpsys window | grep -q 'mDreamingLockscreen=true'; then
  "$ADB" -s emulator-5554 shell input keyevent WAKEUP
  "$ADB" -s emulator-5554 shell wm dismiss-keyguard; sleep 2
  "$ADB" -s emulator-5554 shell input text 1234
  "$ADB" -s emulator-5554 shell input keyevent ENTER; sleep 2
fi
for _ in $(seq 30); do
  "$ADB" -s emulator-5554 shell ls /sdcard/Pictures >/dev/null 2>&1 && break
  sleep 1
done
"$ADB" -s emulator-5554 emu avd hostmicon >/dev/null || true
"$ADB" -s emulator-5554 install -r "$APK"
"$ADB" -s emulator-5554 push "$ROOT/docs/demo-qr.png" /sdcard/Pictures/demo-qr.png >/dev/null
"$ADB" -s emulator-5554 shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
  -d file:///sdcard/Pictures/demo-qr.png >/dev/null
if [ "${1:-}" = --reset ]; then "$ADB" -s emulator-5554 shell pm clear "$PKG" >/dev/null; fi
for p in RECORD_AUDIO CAMERA; do "$ADB" -s emulator-5554 shell pm grant "$PKG" "android.permission.$p"; done
"$ADB" -s emulator-5554 shell cmd media_session volume --stream 3 --set 13 >/dev/null
"$ADB" -s emulator-5554 shell am start -n "$PKG/.MainActivity" >/dev/null
echo "Ready. Log: $LOG"
