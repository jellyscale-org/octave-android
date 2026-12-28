#!/usr/bin/env bash
# Full gate (default): three runs on one emulator, each the whole scripted walk and then 100 random single taps.
# Fast preflight (--fast): one such seed on an emulator already up 10 minutes.
# Fast preflight, not the full gate: for TV PRs touching focus, navigation, layout, state restoration or the player shell.
# The full gate remains required before merge for structural changes and before release; release also needs device checks.
# Short gate (--short), not yet the rule for any change: the whole scripted walk once, then all three seeds' random
# taps, the last two from a freshly opened Home walked only as far as rebuilds the walk's end.
# Installs with adb on the named emulator only, never through Gradle, which installs on every attached device.
# Both packages are uninstalled first, so nothing an earlier run kept stands in this one's way.
# The run goes on on the emulator and writes its report there, so a lost adb connection does not lose it.
# A failed check leaves its screenshot in app-tv/build/outputs/focus-gate/.
# Usage: focus-gate.sh [--fast | --short] <emulator serial> [am instrument arguments]
set -euo pipefail

refuse() {
  echo "Not the focus gate: $1" >&2
  exit 1
}

has_line() {
  [[ $'\n'$1$'\n' == *$'\n'"$2"$'\n'* ]]
}

read_uptime() {
  local reading
  reading="$("$adb" -s "$serial" shell cat /proc/uptime </dev/null | tr -d '\r')" || return 1
  reading="${reading%%.*}"
  [[ $reading =~ ^[0-9]+$ ]] || return 1
  uptime="$reading"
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
      ((unreadable < 30)) || refuse "no result: the emulator could not be read for 5 minutes"
    fi
    sleep 10
  done
}

mode=full
kind="Focus gate"
if [[ ${1-} == --fast ]]; then
  mode=fast
  kind="Fast preflight"
  shift
  echo "Fast preflight, not the full gate: one seed, the whole scripted walk and then 100 random presses."
elif [[ ${1-} == --short ]]; then
  mode=short
  kind="Short gate"
  shift
  echo "Short gate, not the full gate: the whole scripted walk once, then three seeds' 100 random presses."
fi

(($# >= 1)) || refuse "usage: focus-gate.sh [--fast | --short] <emulator serial> [am instrument arguments]"
[[ $1 =~ ^emulator-[0-9]+$ ]] || refuse "the serial must be emulator-NNNN"
serial="$1"
shift
extra_args=$#
if [[ $mode == fast ]] && ((extra_args > 0)); then
  refuse "fast preflight runs one seed and takes no am instrument arguments"
fi
if [[ $mode == short ]] && ((extra_args > 0)); then
  refuse "the short gate chooses what runs and takes no am instrument arguments"
fi
if ((extra_args > 0)); then
  kind="Filtered run"
fi
adb="${ANDROID_HOME:?}/platform-tools/adb"
android="$(cd "$(dirname "$0")/../.." && pwd)"
outputs="$android/app-tv/build/outputs/apk"

marks="$("$adb" -s "$serial" shell 'getprop ro.boot.qemu; getprop ro.kernel.qemu' </dev/null | tr -d '\r')" ||
  refuse "the device cannot be read"
has_line "$marks" 1 || refuse "the device does not report itself as an emulator"

# After a boot Android TV can draw a notification of its own over the top-right corner, covering what is drawn
# there. It was seen drawn about 8 minutes after a boot, in one observation only; waiting until the
# emulator has been up for 10 leaves a margin. (Two other cold boots posted it about 20 s in, without it showing
# in screenshots.) This needs a cold boot: a restored snapshot keeps its uptime.
settled=600
if [[ $mode == fast ]]; then
  read_uptime || refuse "the emulator's uptime cannot be read"
  if ((uptime < settled)); then
    refuse "fast preflight needs an emulator up at least $settled s (now $uptime s); warm it or run the full gate"
  fi
fi

# Read before the build: what is built is what is checked.
commit="$(git -C "$android" rev-parse HEAD)" || refuse "the app's commit cannot be read"
changes="$(git -C "$android" status --porcelain)" || refuse "the checkout cannot be read"
if [[ -n $changes ]]; then
  commit+=" with uncommitted changes"
fi
load_at_start="$(computer_load)"
trap verdict EXIT

mise exec -C "$android" -- "$android/gradlew" -p "$android" :app-tv:assembleDebug :app-tv:assembleDebugAndroidTest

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
"$adb" -s "$serial" install -t "$outputs/debug/app-tv-debug.apk"
"$adb" -s "$serial" install -t "$outputs/androidTest/debug/app-tv-debug-androidTest.apk"

if [[ $mode != fast ]]; then
  read_uptime || refuse "the emulator's uptime cannot be read"
  if ((uptime < settled)); then
    echo "The emulator has been up $uptime s: waiting $((settled - uptime)) s for its startup notification to pass."
    sleep $((settled - uptime))
  fi
fi

seeds=(1 2 3)
if [[ $mode == fast ]]; then
  seeds=(1)
fi
local_shots="$android/app-tv/build/outputs/focus-gate"
mkdir -p "$local_shots"
for seed in "${seeds[@]}"; do
  rm -f "$local_shots/focus-gate-failure-seed$seed.png"
done

instrument_args=(-w)
if [[ $mode != full ]]; then
  instrument_args+=(-e class 'dev.octave.tv.FocusTest#firstRun')
fi
if [[ $mode == short ]]; then
  instrument_args+=(-e endings 3)
fi
instrument_args+=("$@")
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

if ((extra_args > 0)); then
  echo "Filtered run: not the gate." >&2
  [[ $result == *$'\nOK ('[1-9]* ]] || refuse "the filtered run did not pass"
  exit
fi
# Refuses a report that does not say the seed did this.
require_report() {
  [[ $result == *"seed $1: $2"* ]] || refuse "seed $1 did not report $3"
}
case $mode in
  full)
    has_line "$result" 'OK (3 tests)' || refuse "the full gate must report OK (3 tests)"
    walks=(1 2 3) endings=() ;;
  fast)
    has_line "$result" 'OK (1 test)' || refuse "the fast preflight must report OK (1 test)"
    walks=(1) endings=() ;;
  short)
    has_line "$result" 'OK (1 test)' || refuse "the short gate must report OK (1 test)"
    walks=(1) endings=(2 3) ;;
esac
for seed in "${walks[@]}"; do
  require_report "$seed" "the whole scripted walk" "the whole scripted walk"
done
for seed in "${endings[@]}"; do
  require_report "$seed" "random ending" "its random ending"
done
