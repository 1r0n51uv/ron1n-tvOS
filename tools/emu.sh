#!/usr/bin/env bash
# Emulatore Android TV 11 (x86) per provare l'app senza occupare la TV vera.
# Uso: tools/emu.sh start | stop | install | key <tasto…> | shot <file> | forward-qr
# L'SDK dell'emulatore sta in ~/android-emu (fuori dal repo); l'APK x86 si fa con -PemuAbi=x86.
set -euo pipefail
export ANDROID_SDK_ROOT="$HOME/android-emu" ANDROID_AVD_HOME="$HOME/android-emu/avd"
E=emulator-5554
case "${1:-}" in
  start)
    pgrep -f "qemu-system.*tvos|emulator.*-avd tvos" >/dev/null && { echo "già acceso"; exit 0; }
    nohup "$ANDROID_SDK_ROOT/emulator/emulator" -avd tvos -no-window -no-audio -no-boot-anim -no-snapshot \
      -gpu swiftshader_indirect -memory 1536 >/tmp/emu.log 2>&1 &
    adb wait-for-device; until [ "$(adb -s $E shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done; echo "pronto" ;;
  stop) adb -s $E emu kill || true ;;
  install) adb -s $E install -r "$(dirname "$0")/../app/build/outputs/apk/release/ron1n-tvos-release.apk" ;;
  key) shift; for k in "$@"; do adb -s $E shell input keyevent "$k"; sleep "${KEY_WAIT:-1}"; done ;;
  shot) adb -s $E exec-out screencap -p > "${2:-/tmp/emu.png}" ;;
  forward-qr)
    # La porta del server «dal telefono» dell'app (uid dell'app) inoltrata su localhost.
    uid=$(adb -s $E shell dumpsys package it.ron1n.tvos | grep -m1 userId= | sed 's/.*userId=//' | tr -d '\r')
    p=$(adb -s $E shell "cat /proc/net/tcp /proc/net/tcp6" | awk -v u="$uid" '$4=="0A" && $8==u{split($2,a,":"); print a[2]}' | while read h; do printf '%d\n' 0x$h; done | tail -1)
    [ -n "$p" ] && adb -s $E forward tcp:$p tcp:$p >/dev/null && echo "$p" ;;
  *) sed -n 2,4p "$0"; exit 1 ;;
esac
