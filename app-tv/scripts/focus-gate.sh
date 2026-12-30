#!/usr/bin/env bash
# Smoke walk (default, or --fast): one scripted walk on one emulator without random presses.
# Full gate (--full): three runs on one emulator, each the whole scripted walk and then 100 random single taps.
# Regular PRs rely on fast Compose and unit tests; run the smoke walk after major navigation or layout rewrites,
# and run --full before release alongside real devices.
# Installs with adb on the named emulator only, never through Gradle, which installs on every attached device.
# Both packages are uninstalled first, so nothing an earlier run kept stands in this one's way.
# The run goes on on the emulator and writes its report there, so a lost adb connection does not lose it.
# A failed check leaves its screenshot in app-tv/build/outputs/focus-gate/.
# Usage: focus-gate.sh [--full|--fast] [--skip-build] <emulator serial> [am instrument arguments]
set -euo pipefail

refuse() {
  echo "Not the focus gate: $1" >&2
  exit 1
}

has_line() {
  [[ $'\n'$1$'\n' == *$'\n'"$2"$'\n'* ]]
}

wait_for_boot() {
  local attempt=0 completed
  while ((attempt < 30)); do
    completed="$("$adb" -s "$serial" shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r')" || completed=""
    if [[ $completed == 1 ]]; then
      return 0
    fi
    attempt=$((attempt + 1))
    sleep 2
  done
  refuse "the emulator did not finish booting within 60 s"
}

suppress_notifications() {
  # Best-effort suppression of heads-up notifications that can cover the top-right corner.
  "$adb" -s "$serial" shell settings put global heads_up_notifications_enabled 0 </dev/null >/dev/null 2>&1 || true
  "$adb" -s "$serial" shell cmd notification set_dnd on </dev/null >/dev/null 2>&1 || true
}

computer_load() {
  cut -d' ' -f1-3 /proc/loadavg
}

# Printed however the run ends, so it says enough to be trusted later.
verdict() {
  local status=$? result=failed
  if ((status == 0)); then result=passed; fi
  echo "$kind $result: app commit $commit; this computer's load at start $load_at_start, at end $(computer_load)."
}

# Sets `result` to the run's own report once it has ended. A read that fails is made again: only the report says how
# the run went, and the run is never started again.
await_report() {
  # Whether the run is still going is asked before its report is read, so that a run found gone has written all it
  # will. The pattern's brackets keep this command from finding itself.
  local ask="pgrep -f '[e]cho $ended' >/dev/null && echo running; cat $report 2>/dev/null; echo; echo answered"
  local answer unreadable=0 unseen=0
  while true; do
    if answer="$(timeout 60 "$adb" -s "$serial" shell "$ask" </dev/null 2>/dev/null | tr -d '\r')" &&
      [[ $answer == *$'\nanswered' ]]; then
      unreadable=0
      result="${answer%$'\n'answered}"
      if has_line "$result" "$ended"; then
        return
      fi
      # A process shows no command line for a moment while it starts, so it takes two looks to find it gone.
      if [[ $result == running$'\n'* ]]; then
        unseen=0
      elif ((++unseen == 2)); then
        echo "$result"
        refuse "no result: the run is not going on the emulator and did not say how it went"
      fi
    else
      unreadable=$((unreadable + 1))
      ((unreadable < 100)) || refuse "no result: the emulator could not be read for 5 minutes"
    fi
    sleep 3
  done
}

mode=smoke
fast_flag=false
skip_build=false
kind="Focus smoke walk"
while (($# > 0)); do
  case "$1" in
    --full)
      [[ $fast_flag == false ]] || refuse "cannot combine --full and --fast"
      mode=full
      kind="Full focus gate"
      shift
      ;;
    --fast)
      [[ $mode != full ]] || refuse "cannot combine --full and --fast"
      fast_flag=true
      kind="Focus smoke walk"
      shift
      ;;
    --skip-build)
      skip_build=true
      shift
      ;;
    --)
      shift
      break
      ;;
    -*)
      refuse "usage: focus-gate.sh [--full|--fast] [--skip-build] <emulator serial> [am instrument arguments]"
      ;;
    *)
      break
      ;;
  esac
done
if [[ $fast_flag == true ]]; then
  echo "Fast mode (--fast) runs the default single scripted smoke walk (no random presses)."
fi

(($# >= 1)) || refuse "usage: focus-gate.sh [--full|--fast] [--skip-build] <emulator serial> [am instrument arguments]"
[[ $1 =~ ^emulator-[0-9]+$ ]] || refuse "the serial must be emulator-NNNN"
serial="$1"
shift
extra_args=$#
if ((extra_args > 0)); then
  if [[ $mode == full ]]; then
    refuse "the full gate runs all three seeds and takes no am instrument arguments"
  fi
  if [[ $fast_flag == true ]]; then
    refuse "fast mode runs the smoke walk and takes no am instrument arguments"
  fi
  mode=filtered
  kind="Filtered run"
fi
adb="${ANDROID_HOME:?}/platform-tools/adb"
android="$(cd "$(dirname "$0")/../.." && pwd)"
outputs="$android/app-tv/build/outputs/apk"

marks="$("$adb" -s "$serial" shell 'getprop ro.boot.qemu; getprop ro.kernel.qemu' </dev/null | tr -d '\r')" ||
  refuse "the device cannot be read"
has_line "$marks" 1 || refuse "the device does not report itself as an emulator"

wait_for_boot
suppress_notifications

# Read before the build: what is built is what is checked.
commit="$(git -C "$android" rev-parse HEAD)" || refuse "the app's commit cannot be read"
changes="$(git -C "$android" status --porcelain)" || refuse "the checkout cannot be read"
if [[ -n $changes ]]; then
  commit+=" with uncommitted changes"
fi
load_at_start="$(computer_load)"
trap verdict EXIT

app_apk="$outputs/debug/app-tv-debug.apk"
test_apk="$outputs/androidTest/debug/app-tv-debug-androidTest.apk"
if [[ $skip_build == true ]]; then
  [[ -f $app_apk ]] || refuse "cannot skip build: missing $app_apk"
  [[ -f $test_apk ]] || refuse "cannot skip build: missing $test_apk"
else
  mise exec -C "$android" -- "$android/gradlew" -p "$android" :app-tv:assembleDebug :app-tv:assembleDebugAndroidTest
fi

app=cloud.jellyscale.octave.dogfood
# A fresh install starts the gate's oracles at the app's defaults: no kept setting, sign-in, film or screenshot.
for package in "$app" "$app.test"; do
  # Uninstalling fails where the package is not installed, so what is left is read afterwards.
  "$adb" -s "$serial" uninstall "$package" >/dev/null 2>&1 || true
done
installed="$("$adb" -s "$serial" shell pm list packages "$app" </dev/null | tr -d '\r')" ||
  refuse "the installed packages cannot be read"
for package in "$app" "$app.test"; do
  ! has_line "$installed" "package:$package" || refuse "$package could not be uninstalled"
done
"$adb" -s "$serial" install -t "$app_apk"
"$adb" -s "$serial" install -t "$test_apk"

case "$mode" in
  smoke)
    seeds=(1)
    instrument_args=(-w -e class 'dev.octave.tv.FocusTest#smokeWalk')
    ;;
  full)
    seeds=(1 2 3)
    instrument_args=(-w -e class 'dev.octave.tv.FocusTest#firstRun,dev.octave.tv.FocusTest#secondRun,dev.octave.tv.FocusTest#thirdRun')
    ;;
  filtered)
    seeds=(1 2 3)
    instrument_args=(-w "$@")
    ;;
esac

local_shots="$android/app-tv/build/outputs/focus-gate"
mkdir -p "$local_shots"
for seed in "${seeds[@]}"; do
  rm -f "$local_shots/focus-gate-failure-seed$seed.png"
done

# The report is named for this run alone, so an earlier run's is never read as this one's.
run_id="$(date +%s)-$$"
report="/data/local/tmp/focus-gate-$run_id.txt"
ended="focus gate run $run_id ended"
runner="$app.test/androidx.test.runner.AndroidJUnitRunner"
# Started apart from adb's shell, which takes its commands with it when the connection drops. A start that reports a
# failure may still have started, which the report tells.
"$adb" -s "$serial" shell \
  "nohup sh -c 'am instrument ${instrument_args[*]} $runner >$report 2>&1; echo $ended >>$report' >/dev/null 2>&1 &" \
  </dev/null || echo "Starting the run reported a failure; reading what it did." >&2
# am instrument exits with 0 even when tests fail, so the result is read from its report.
await_report
result="${result#running$'\n'}"
echo "$result"
for seed in "${seeds[@]}"; do
  shot="focus-gate-failure-seed$seed.png"
  "$adb" -s "$serial" shell run-as "$app" ls "files/$shot" </dev/null >/dev/null 2>&1 || continue
  "$adb" -s "$serial" exec-out run-as "$app" cat "files/$shot" </dev/null >"$local_shots/$shot"
  echo "Screenshot of the failed check: $local_shots/$shot" >&2
done

if [[ $mode == filtered ]]; then
  echo "Filtered run: not the gate." >&2
  [[ $result == *$'\nOK ('[1-9]* ]] || refuse "the filtered run did not pass"
  exit
fi
if [[ $mode == smoke ]]; then
  has_line "$result" 'OK (1 test)' || refuse "the smoke walk must report OK (1 test)"
else
  has_line "$result" 'OK (3 tests)' || refuse "the full gate must report OK (3 tests)"
fi
for seed in "${seeds[@]}"; do
  [[ $result == *"seed $seed: the whole scripted walk"* ]] ||
    refuse "seed $seed did not report the whole scripted walk"
done
