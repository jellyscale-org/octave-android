#!/usr/bin/env bash
# What focus-gate.sh makes of a run, in a throwaway repository with stand-ins for the emulator behind adb, for mise
# (which would build the APKs) and for the script's waits. What the script runs on the device runs here, in a shell.
# Usage: test-focus-gate.sh
set -euo pipefail

scripts="$(cd "$(dirname "$0")" && pwd)"
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.invalid
export GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.invalid
checkout="$scratch/checkout"
export DEVICE="$scratch/device"
failed=0
app=cloud.jellyscale.octave.dogfood

whole_walk() {
  printf 'seed %s: the whole scripted walk, 3 steps to its last (DOWN), then 100 random taps\n' "$@"
}
other_ending() {
  printf "seed %s: random ending after the walk's end rebuilt in 3 steps, then 100 random taps\n" "$@"
}
passing="$(whole_walk 1 2 3)"$'\n\nOK (3 tests)'
passing_short="$(whole_walk 1)"$'\n'"$(other_ending 2 3)"$'\n\nOK (1 test)'
passing_fast="$(whole_walk 1)"$'\n\nOK (1 test)'
failing=$'java.lang.AssertionError: WRONG focus\n\nFAILURES!!!\nTests run: 3,  Failures: 1'

stand_in() {
  mkdir -p "$(dirname "$1")"
  printf '#!/usr/bin/env bash\n%s\n' "$2" >"$1"
  chmod +x "$1"
}

# adb: the device's own commands run in a shell here, its paths under $DEVICE. While $DEVICE/drops is above zero, a
# call made after the run has started finds no device.
stand_in "$scratch/sdk/platform-tools/adb" 'echo "$*" >>"$DEVICE/calls"
shift 2
if [[ -e $DEVICE/started && -s $DEVICE/drops ]] && (($(<"$DEVICE/drops") > 0)); then
  echo $(($(<"$DEVICE/drops") - 1)) >"$DEVICE/drops"
  echo "adb: device not found" >&2
  exit 1
fi
command=$1
shift
case $command in
  install) if [[ $* == *androidTest* ]]; then echo package:'"$app"'.test; else echo package:'"$app"'; fi >>"$DEVICE/packages" ;;
  uninstall)
    grep -qxF "package:$1" "$DEVICE/packages" && [[ -z ${UNINSTALL_FAILS-} ]] || exit 1
    sed -i "/^package:$1\$/d" "$DEVICE/packages" ;;
  shell | exec-out)
    line="${*//\/data\/local\/tmp/$DEVICE/tmp}"
    [[ $line != *"am instrument"* || -z ${START_LOST-} ]] || exit 1
    PATH="$DEVICE/bin:$PATH" bash -c "${line//\/proc\/uptime/$DEVICE/uptime}" || exit
    if [[ $line == *"am instrument"* ]]; then
      touch "$DEVICE/started"
      [[ -z ${DROP_AT_START-} ]] || exit 1
    fi ;;
esac'

stand_in "$scratch/bin/mise" 'exit 0'
# The waits between reads take no time here.
stand_in "$scratch/bin/sleep" 'exec /usr/bin/sleep 0.05'

fresh_device() {
  rm -rf "$DEVICE" "$checkout"
  mkdir -p "$DEVICE/tmp" "$DEVICE/app/files" "$checkout/app-tv/scripts"
  touch "$DEVICE/packages" "$DEVICE/instrumented"
  echo '1000.00 900.00' >"$DEVICE/uptime"
  stand_in "$DEVICE/bin/getprop" 'echo 1'
  stand_in "$DEVICE/bin/pm" 'grep -F "$3" "$DEVICE/packages" || true'
  stand_in "$DEVICE/bin/run-as" 'cd "$DEVICE/app" && shift && "$@"'
  # Finds nothing while $DEVICE/unseen is above zero.
  stand_in "$DEVICE/bin/pgrep" 'if [[ -s $DEVICE/unseen ]] && (($(<"$DEVICE/unseen") > 0)); then
  echo $(($(<"$DEVICE/unseen") - 1)) >"$DEVICE/unseen"
  exit 1
fi
exec /usr/bin/pgrep "$@"'
  stand_in "$DEVICE/bin/am" 'echo "$*" >>"$DEVICE/instrumented"
if [[ -n ${AM_DIES-} ]]; then
  kill -9 $PPID
  exit
fi
/usr/bin/sleep 0.3
[[ -z ${AM_SCREENSHOT-} ]] || echo png >"$DEVICE/app/files/$AM_SCREENSHOT"
printf "%s\n" "$AM_SAYS"'
  cp "$scripts/focus-gate.sh" "$checkout/app-tv/scripts/"
  echo 'build/' >"$checkout/.gitignore"
  git -C "$checkout" init -q -b main
  git -C "$checkout" add -A
  git -C "$checkout" commit -qm first
}

# Runs the gate; extra words are environment variables for this run.
gate() {
  status=0
  said="$(env PATH="$scratch/bin:$PATH" ANDROID_HOME="$scratch/sdk" AM_SAYS="$passing" "$@" \
    timeout 60 "$checkout/app-tv/scripts/focus-gate.sh" $mode emulator-5554 2>&1)" || status=$?
}
mode=

fail() {
  printf 'FAIL: %s\n%s\n' "$1" "$said" >&2
  failed=1
}

runs_started() {
  wc -l <"$DEVICE/instrumented"
}

expect_pass() {
  ((status == 0)) || fail "$1: the gate failed"
  [[ $said == *"passed: app commit"* ]] || fail "$1: no passing verdict"
  (($(runs_started) == 1)) || fail "$1: the run was started $(runs_started) times"
}

expect_failure() {
  local name="$1" reason="$2"
  ((status != 0)) || fail "$name: the gate passed"
  [[ $said == *"$reason"* ]] || fail "$name: the reason '$reason' was not given"
  [[ $said != *"passed: app commit"* ]] || fail "$name: a passing verdict was printed"
}

expect_verdict() {
  local commit
  commit="$(git -C "$checkout" rev-parse HEAD)"
  [[ $said =~ "app commit $commit;"[^$'\n']*"load at start "[0-9.]+" "[0-9.]+" "[0-9.]+", at end "[0-9.]+ ]] ||
    fail "$1: the verdict does not name the commit and the load"
}

fresh_device
gate
expect_pass "a clean run"
expect_verdict "a clean run"
[[ $said == *"$passing"* ]] || fail "a clean run: the run's own report was not shown"
calls="$(<"$DEVICE/calls")"
[[ $calls == *"uninstall $app"$'\n'*"uninstall $app.test"$'\n'*" install "*" install "* ]] ||
  fail "a clean run: both packages were not uninstalled before they were installed"

fresh_device
git -C "$checkout" commit -qm second --allow-empty
echo changed >"$checkout/changed"
gate
[[ $said == *"with uncommitted changes"* ]] || fail "a changed checkout: the verdict does not say so"

fresh_device
gate AM_SAYS="$failing" AM_SCREENSHOT=focus-gate-failure-seed2.png
expect_failure "a failing test" "the full gate must report OK (3 tests)"
expect_verdict "a failing test"
[[ $said == *"WRONG focus"* ]] || fail "a failing test: the run's own report was not shown"
[[ -s $checkout/app-tv/build/outputs/focus-gate/focus-gate-failure-seed2.png ]] ||
  fail "a failing test: its screenshot was not fetched"

fresh_device
gate AM_SAYS="$(whole_walk 1 3)"$'\n\nOK (3 tests)'
expect_failure "a seed with no whole walk" "seed 2 did not report the whole scripted walk"

fresh_device
gate
[[ $(<"$DEVICE/instrumented") != *"-e "* ]] || fail "the full gate: it narrowed what the emulator runs"

fresh_device
mode=--short
gate AM_SAYS="$passing_short"
expect_pass "a short gate"
[[ $(<"$DEVICE/instrumented") == *"-e class dev.octave.tv.FocusTest#firstRun -e endings 3 "* ]] ||
  fail "a short gate: the run was not asked for the three endings"
gate AM_SAYS="$passing_fast"
expect_failure "a fast preflight's report as a short gate" "seed 2 did not report its random ending"
gate AM_SAYS="$(whole_walk 1)"$'\n'"$(other_ending 2)"$'\n\nOK (1 test)'
expect_failure "a short gate missing its last ending" "seed 3 did not report its random ending"
gate AM_SAYS="$(other_ending 2 3)"$'\n\nOK (1 test)'
expect_failure "a short gate with no whole walk" "seed 1 did not report the whole scripted walk"
gate AM_SAYS="$failing" AM_SCREENSHOT=focus-gate-failure-seed3.png
expect_failure "a failing short gate" "the short gate must report OK (1 test)"
[[ -s $checkout/app-tv/build/outputs/focus-gate/focus-gate-failure-seed3.png ]] ||
  fail "a failing short gate: its screenshot was not fetched"

fresh_device
status=0
said="$(env PATH="$scratch/bin:$PATH" ANDROID_HOME="$scratch/sdk" timeout 60 "$checkout/app-tv/scripts/focus-gate.sh" \
  --short emulator-5554 -e class dev.octave.tv.FocusTest#secondRun 2>&1)" || status=$?
expect_failure "a short gate with am arguments" "takes no am instrument arguments"

fresh_device
mode=--fast
gate AM_SAYS="$passing_fast"
[[ $(<"$DEVICE/instrumented") != *"endings"* ]] || fail "a fast preflight: it was asked for the endings"
expect_pass "a fast preflight"
gate AM_SAYS=$'\nOK (1 test)'
expect_failure "a fast preflight with no whole walk" "seed 1 did not report the whole scripted walk"
mode=

# A process shows no command line for a moment while it starts, so a look for the run can miss it.
fresh_device
echo 1 >"$DEVICE/unseen"
gate
expect_pass "a run not seen at the first look"
(($(<"$DEVICE/unseen") == 0)) || fail "a run not seen at the first look: it was seen"

fresh_device
echo 5 >"$DEVICE/drops"
gate
expect_pass "a connection dropped during the run"
(($(<"$DEVICE/drops") == 0)) || fail "a connection dropped during the run: it was never dropped"

fresh_device
gate DROP_AT_START=1
expect_pass "a connection dropped as the run started"

fresh_device
echo 1000 >"$DEVICE/drops"
gate
expect_failure "a connection that never comes back" "the emulator could not be read"

# An earlier run's report stands on the device, and this run dies, or never starts, without writing how it went.
for lost in AM_DIES START_LOST; do
  fresh_device
  gate
  expect_pass "$lost: the earlier run"
  gate "$lost=1"
  expect_failure "$lost after a passing run" "no result: the run is not going on the emulator"
  [[ $said != *"OK (3 tests)"$'\n'* ]] || fail "$lost: the earlier run's result was read"
done

fresh_device
echo "package:$app" >"$DEVICE/packages"
gate UNINSTALL_FAILS=1
expect_failure "an app that stays installed" "$app could not be uninstalled"
(($(runs_started) == 0)) || fail "an app that stays installed: a run was started"

((failed == 0)) || exit 1
echo "Focus gate script tests passed."
