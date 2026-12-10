#!/usr/bin/env bash
# Installs an APK on one named device. An emulator takes any APK. A physical TV takes only an APK that is not
# debuggable and not signed with a debug key. Nothing else is installed on. Usage: install.sh <serial> <apk>
set -euo pipefail

refuse() {
  echo "Not installed: $1" >&2
  exit 1
}

(($# == 2)) && [[ -n $1 && -f $2 ]] || refuse "usage: install.sh <serial> <apk>"
serial="$1"
apk="$2"
adb="${ANDROID_HOME:?}/platform-tools/adb"

on_device() {
  "$adb" -s "$serial" shell "$@" </dev/null | tr -d '\r'
}

install_apk() {
  "$adb" -s "$serial" install -r "$apk"
  exit
}

# Text is matched in the shell itself: a helper that failed to run must never read as "nothing found".
has_line() {
  [[ $'\n'$1$'\n' == *$'\n'"$2"$'\n'* ]]
}

emulator_marks="$(on_device 'getprop ro.boot.qemu; getprop ro.kernel.qemu')" || refuse "the device cannot be read"
if has_line "$emulator_marks" 1; then
  install_apk
fi

features="$(on_device pm list features)" || refuse "the device cannot be read"
has_line "$features" 'feature:android.software.leanback' || refuse "the device is neither a TV nor an emulator"

tools="$ANDROID_HOME/build-tools/36.0.0"
badging="$("$tools/aapt2" dump badging "$apk")" || refuse "the APK cannot be read"
if has_line "$badging" 'application-debuggable'; then
  refuse "a debuggable APK goes on an emulator only"
fi
certificates="$("$tools/apksigner" verify --print-certs "$apk" 2>/dev/null)" || refuse "the APK's signature does not verify"
[[ $certificates == *"certificate DN:"* ]] || refuse "the APK names no signer"
if [[ $certificates == *"CN=Android Debug"* ]]; then
  refuse "a debug-signed APK goes on an emulator only"
fi
install_apk
