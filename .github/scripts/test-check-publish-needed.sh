#!/usr/bin/env bash
# Tests .github/scripts/check-publish-needed.sh in a throwaway git repository with stand-ins for curl and sleep.
# Usage: .github/scripts/test-check-publish-needed.sh
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/check-publish-needed.sh"
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.invalid
export GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.invalid
failed=0

stand_in() {
  mkdir -p "$(dirname "$1")"
  printf '#!/usr/bin/env bash\n%s\n' "$2" >"$1"
  chmod +x "$1"
}

expect() {
  [[ $2 == "$3" ]] && return 0
  echo "FAIL: $1: expected '$3', got '$2'; the script said: $said" >&2
  failed=1
}

expect_said() {
  [[ $said == *"$2"* ]] || expect "$1" "$said" "… $2 …"
}

stand_in "$scratch/path/sleep" 'echo "$*" >>"$CALLS/sleeps"'
stand_in "$scratch/path/curl" 'url="${!#}"
printf "%s\n" "$*" >>"$CALLS/arguments"
for argument; do
  case $argument in
    @/dev/*) cat "${argument#@}" >>"$CALLS/headers" ;;
  esac
done
if [[ $url == *"/workflows/android.yml/runs"* ]]; then
  echo "android" >>"$CALLS/steps"
  status="${ANDROID_STATUS:-200}"
  printf "%s\n%s" "${ANDROID_BODY:-}" "$status"
elif [[ $url == *"/workflows/ci.yml/runs"* ]]; then
  count=0
  [[ ! -f "$CALLS/ci-count" ]] || count="$(cat "$CALLS/ci-count")"
  count=$((count + 1))
  echo "$count" >"$CALLS/ci-count"
  echo "ci-$count" >>"$CALLS/steps"
  status="${CI_STATUS:-200}"
  if [[ $count == 1 && -n ${CI_BODY_FIRST:-} ]]; then
    printf "%s\n%s" "$CI_BODY_FIRST" "$status"
  else
    printf "%s\n%s" "${CI_BODY:-}" "$status"
  fi
else
  echo "unknown" >>"$CALLS/steps"
  printf "{}\n404"
fi'

make_repo() {
  rm -rf "$scratch/origin" "$scratch/checkout"
  git init -q -b main "$scratch/origin"
  git -C "$scratch/origin" config receive.denyCurrentBranch ignore
  mkdir -p "$scratch/origin/app-tv/src/main/kotlin" "$scratch/origin/app-tv/src/debug" \
    "$scratch/origin/app-tv/src/test" "$scratch/origin/app-tv/scripts" \
    "$scratch/origin/.github/workflows" "$scratch/origin/spec/contract"
  echo "class Main" >"$scratch/origin/app-tv/src/main/kotlin/Main.kt"
  echo "# Readme" >"$scratch/origin/README.md"
  git -C "$scratch/origin" add -A
  git -C "$scratch/origin" commit -qm "base"
  base_sha="$(git -C "$scratch/origin" rev-parse HEAD)"
  git clone -q "file://$scratch/origin" "$scratch/checkout"
}

commit_on_main() {
  local message="$1"
  git -C "$scratch/origin" add -A
  git -C "$scratch/origin" commit -qm "$message" --allow-empty
  git -C "$scratch/checkout" fetch -q origin main
  git -C "$scratch/origin" rev-parse HEAD
}

android_runs() {
  local items="" sep="" sha
  for sha in "$@"; do
    items+="${sep}{\"head_sha\":\"$sha\",\"event\":\"push\",\"head_branch\":\"main\",\"conclusion\":\"success\"}"
    sep=","
  done
  printf '{"workflow_runs":[%s]}' "$items"
}

ci_run() {
  local sha="$1" status="$2" conclusion="$3" id="${4:-10}"
  if [[ -z $conclusion ]]; then
    printf '{"workflow_runs":[{"id":%s,"head_sha":"%s","event":"push","head_branch":"main","status":"%s","conclusion":null}]}' \
      "$id" "$sha" "$status"
  else
    printf '{"workflow_runs":[{"id":%s,"head_sha":"%s","event":"push","head_branch":"main","status":"%s","conclusion":"%s"}]}' \
      "$id" "$sha" "$status" "$conclusion"
  fi
}

run_check() {
  rm -rf "$scratch/calls" "$scratch/output"
  mkdir -p "$scratch/calls"
  : >"$scratch/output"
  status=0
  said="$(cd "$scratch/checkout" && env PATH="$scratch/path:$PATH" CALLS="$scratch/calls" \
    GITHUB_OUTPUT="$scratch/output" GITHUB_REPOSITORY="jellyscale-org/octave-android" \
    GITHUB_REF="refs/heads/main" GITHUB_TOKEN="token-secret" \
    EVENT_NAME="workflow_run" HEAD_SHA="$head_sha" \
    ANDROID_BODY="$(android_runs "$base_sha")" \
    CI_BODY="$(ci_run "$head_sha" completed success)" \
    "$@" "$script" 2>&1)" || status=$?
  publish_out="$(sed -n 's/^publish=//p' "$scratch/output")"
  ref_out="$(sed -n 's/^ref=//p' "$scratch/output")"
  steps=""
  [[ ! -f "$scratch/calls/steps" ]] || steps="$(tr '\n' ' ' <"$scratch/calls/steps")"
  steps="${steps% }"
  if [[ $said == *token-secret* ]]; then
    expect "token not printed" "printed" "hidden"
  fi
  if [[ -f "$scratch/calls/arguments" ]] && grep -q 'token-secret' "$scratch/calls/arguments"; then
    expect "token not on command line" "on command line" "in header fd"
  fi
}

# 1. workflow_dispatch on main always publishes with no API calls.
make_repo
head_sha="$base_sha"
run_check EVENT_NAME=workflow_dispatch GITHUB_TOKEN=
expect "dispatch: status" "$status" 0
expect "dispatch: publish" "$publish_out" "true"
expect "dispatch: ref" "$ref_out" "$base_sha"
expect "dispatch: no API calls" "$steps" ""

# 2. workflow_dispatch off main is refused.
run_check EVENT_NAME=workflow_dispatch GITHUB_REF=refs/heads/feature
expect "dispatch off main: status" "$status" 1
expect_said "dispatch off main: reason" "only main can be published"

# 3. Non-hash HEAD_SHA is refused.
head_sha='not-a-sha$(touch /tmp/never)'
run_check
expect "bad sha: status" "$status" 1
expect_said "bad sha: reason" "HEAD_SHA is not a full commit hash"

# 4. Commit not on origin/main is refused.
make_repo
git -C "$scratch/checkout" commit -qm "off main" --allow-empty
head_sha="$(git -C "$scratch/checkout" rev-parse HEAD)"
run_check
expect "off main: status" "$status" 1
expect_said "off main: reason" "not on origin's main"

# 5. Non-shipped files only -> skipped, no ci check needed.
make_repo
echo "more docs" >>"$scratch/origin/README.md"
echo "tv docs" >"$scratch/origin/app-tv/README.md"
echo "workflow" >"$scratch/origin/.github/workflows/publish-android-tv.yml"
echo "test" >"$scratch/origin/app-tv/src/test/FooTest.kt"
echo "debug" >"$scratch/origin/app-tv/src/debug/Debug.kt"
echo "spec" >"$scratch/origin/spec/contract/contract.json"
echo "script" >"$scratch/origin/app-tv/scripts/focus-gate.sh"
head_sha="$(commit_on_main "docs and dev only")"
run_check
expect "non-shipped: status" "$status" 0
expect "non-shipped: publish" "$publish_out" "false"
expect "non-shipped: skips ci check" "$steps" "android"
expect_said "non-shipped: notice" "Skipped:"

# 6. Empty commit -> skipped.
make_repo
head_sha="$(commit_on_main "empty commit")"
run_check
expect "empty: status" "$status" 0
expect "empty: publish" "$publish_out" "false"
expect_said "empty: notice" "no files changed"

# 7. Shipped file, markdown inside src/main, build script, and unknown path all publish.
for path in app-tv/src/main/kotlin/Main.kt app-tv/src/main/assets/note.md app-tv/scripts/build-play-bundle.sh unknown/file.txt; do
  make_repo
  mkdir -p "$(dirname "$scratch/origin/$path")"
  echo "change" >>"$scratch/origin/$path"
  head_sha="$(commit_on_main "change $path")"
  run_check
  expect "shipped $path: status" "$status" 0
  expect "shipped $path: publish" "$publish_out" "true"
  expect "shipped $path: ref" "$ref_out" "$head_sha"
  expect "shipped $path: checked ci" "$steps" "android ci-1"
done

# 8. Rename from shipped dir to non-shipped dir still publishes (--no-renames).
make_repo
git -C "$scratch/origin" mv app-tv/src/main/kotlin/Main.kt app-tv/src/debug/Main.kt
head_sha="$(commit_on_main "move out of main")"
run_check
expect "rename out of main: status" "$status" 0
expect "rename out of main: publish" "$publish_out" "true"

# 9. Cancelled intermediate app commit followed by docs-only commit still publishes.
make_repo
echo "app change" >>"$scratch/origin/app-tv/src/main/kotlin/Main.kt"
cancelled_sha="$(commit_on_main "cancelled app change")"
echo "docs" >>"$scratch/origin/README.md"
head_sha="$(commit_on_main "docs after cancelled")"
run_check ANDROID_BODY="{\"workflow_runs\":[{\"head_sha\":\"$cancelled_sha\",\"event\":\"push\",\"head_branch\":\"main\",\"conclusion\":\"cancelled\"},{\"head_sha\":\"$base_sha\",\"event\":\"push\",\"head_branch\":\"main\",\"conclusion\":\"success\"}]}"
expect "after cancelled app: status" "$status" 0
expect "after cancelled app: publish" "$publish_out" "true"
expect_said "after cancelled app: names app file" "app-tv/src/main/kotlin/Main.kt"

# 10. Previous passing android run unavailable -> publish anyway ("When unsure, publish").
make_repo
echo "docs" >>"$scratch/origin/README.md"
head_sha="$(commit_on_main "docs with API failure")"
run_check ANDROID_STATUS=500 ANDROID_BODY='{"message":"boom"}'
expect "android API error: status" "$status" 0
expect "android API error: publish" "$publish_out" "true"
expect_said "android API error: notice" "could not be determined"

# 11. ci failure stops with red and plain reason.
make_repo
echo "app" >>"$scratch/origin/app-tv/src/main/kotlin/Main.kt"
head_sha="$(commit_on_main "app with ci failure")"
run_check CI_BODY="$(ci_run "$head_sha" completed failure)"
expect "ci failure: status" "$status" 1
expect_said "ci failure: reason" "conclusion failure"

# 12. Missing ci run stops with red and plain reason.
run_check CI_BODY='{"workflow_runs":[]}'
expect "ci missing: status" "$status" 1
expect_said "ci missing: reason" "no ci workflow run"

# 13. ci API error stops with red and plain reason.
run_check CI_STATUS=500 CI_BODY='{"message":"boom"}'
expect "ci API error: status" "$status" 1
expect_said "ci API error: reason" "HTTP 500"

# 14. ci still running then succeeds -> waits and publishes.
run_check CI_BODY_FIRST="$(ci_run "$head_sha" in_progress "")" CI_BODY="$(ci_run "$head_sha" completed success)"
expect "ci wait: status" "$status" 0
expect "ci wait: publish" "$publish_out" "true"
expect "ci wait: polled twice" "$steps" "android ci-1 ci-2"
expect "ci wait: slept once" "$(cat "$scratch/calls/sleeps")" "15"

# 15. ci stuck in_progress times out red.
run_check CI_BODY="$(ci_run "$head_sha" in_progress "")"
expect "ci timeout: status" "$status" 1
expect_said "ci timeout: reason" "did not finish within"

((failed == 0)) || exit 1
echo "check-publish-needed.sh tests passed."
