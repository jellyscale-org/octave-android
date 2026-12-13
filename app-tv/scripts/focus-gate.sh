#!/usr/bin/env bash
# The focus gate: three runs of at least 500 checked single taps on one emulator, about 25 minutes.
# Installs with adb on the named emulator only, never through Gradle, which installs on every attached device.
# A failed check leaves its screenshot in app-tv/build/outputs/focus-gate/.
# Usage: focus-gate.sh <emulator serial> [am instrument arguments]
set -euo pipefail

refuse() {
  echo "Not the focus gate: $1" >&2
  exit 1
}

has_line() {
  [[ $'\n'$1$'\n' == *$'\n'"$2"$'\n'* ]]
}

(($# >= 1)) || refuse "usage: focus-gate.sh <emulator serial> [am instrument arguments]"
[[ $1 =~ ^emulator-[0-9]+$ ]] || refuse "the serial must be emulator-NNNN"
serial="$1"
shift
extra_args=$#
adb="${ANDROID_HOME:?}/platform-tools/adb"
android="$(cd "$(dirname "$0")/../.." && pwd)"
outputs="$android/app-tv/build/outputs/apk"

marks="$("$adb" -s "$serial" shell 'getprop ro.boot.qemu; getprop ro.kernel.qemu' </dev/null | tr -d '\r')" ||
  refuse "the device cannot be read"
has_line "$marks" 1 || refuse "the device does not report itself as an emulator"

"$android/gradlew" -p "$android" :app-tv:assembleDebug :app-tv:assembleDebugAndroidTest
"$adb" -s "$serial" install -r -t "$outputs/debug/app-tv-debug.apk"
"$adb" -s "$serial" install -r -t "$outputs/androidTest/debug/app-tv-debug-androidTest.apk"

# After a boot Android TV can draw a notification of its own over the top-right corner, covering the account
# button's focus fill. It was seen drawn about 8 minutes after a boot, in one observation only; waiting until the
# emulator has been up for 10 leaves a margin. (Two other cold boots posted it about 20 s in, without it showing
# in screenshots.) This needs a cold boot: a restored snapshot keeps its uptime.
settled=600
uptime="$("$adb" -s "$serial" shell cat /proc/uptime </dev/null | tr -d '\r')" || refuse "the emulator's uptime cannot be read"
uptime="${uptime%%.*}"
[[ $uptime =~ ^[0-9]+$ ]] || refuse "the emulator's uptime cannot be read"
if ((uptime < settled)); then
  echo "The emulator has been up $uptime s: waiting $((settled - uptime)) s for its startup notification to pass."
  sleep $((settled - uptime))
fi

app=cloud.jellyscale.octave.dogfood
shots=(focus-gate-failure-seed{1,2,3}.png)
local_shots="$android/app-tv/build/outputs/focus-gate"
mkdir -p "$local_shots"
for shot in "${shots[@]}"; do
  rm -f "$local_shots/$shot"
  "$adb" -s "$serial" shell run-as "$app" rm -f "files/$shot" </dev/null
done
# The gate's Settings oracle starts at the playback settings' defaults, which the device keeps from run to run.
# Installing stopped the app, so nothing holds the file open.
"$adb" -s "$serial" shell run-as "$app" rm -f files/datastore/playback.preferences_pb </dev/null
# The sign-in walk starts on the address step, so no server is kept from an earlier sign-in, and no sign-in the app
# holds from an earlier run stands before it.
"$adb" -s "$serial" shell run-as "$app" rm -f files/datastore/sign-in.preferences_pb no_backup/sign-in no_backup/sign-in.new </dev/null

# am instrument exits with 0 even when tests fail, so the result is read from its output.
# Read even a failed run's output: adb can exit non-zero without saying why on stdout.
result="$("$adb" -s "$serial" shell am instrument -w "$@" \
  cloud.jellyscale.octave.dogfood.test/androidx.test.runner.AndroidJUnitRunner </dev/null 2>&1 | tr -d '\r')" || true
echo "$result"
for shot in "${shots[@]}"; do
  "$adb" -s "$serial" shell run-as "$app" ls "files/$shot" </dev/null >/dev/null 2>&1 || continue
  "$adb" -s "$serial" exec-out run-as "$app" cat "files/$shot" </dev/null >"$local_shots/$shot"
  echo "Screenshot of the failed check: $local_shots/$shot" >&2
done
if ((extra_args == 0)); then
  has_line "$result" 'OK (3 tests)' || refuse "the full gate must report OK (3 tests)"
else
  echo "Filtered run: not the gate." >&2
  [[ $result == *$'\nOK ('[1-9]* ]] || refuse "the filtered run did not pass"
fi
