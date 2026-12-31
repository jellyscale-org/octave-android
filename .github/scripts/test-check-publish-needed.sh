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
if [[ $url == *"/workflows/publish-android-tv.yml/runs"* ]]; then
  echo "runs" >>"$CALLS/steps"
  printf "%s\n%s" "${PUBLISH_RUNS_BODY:-}" "${PUBLISH_RUNS_STATUS:-200}"
elif [[ $url =~ /actions/runs/([0-9]+)/jobs ]]; then
  run_id="${BASH_REMATCH[1]}"
  echo "jobs-$run_id" >>"$CALLS/steps"
  if [[ -f "$JOBS_DIR/$run_id.status" ]]; then
    status="$(cat "$JOBS_DIR/$run_id.status")"
  else
    status="200"
  fi
  if [[ -f "$JOBS_DIR/$run_id.json" ]]; then
    printf "%s\n%s" "$(cat "$JOBS_DIR/$run_id.json")" "$status"
  else
    printf "{\"total_count\":0,\"jobs\":[]}\n%s" "$status"
  fi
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
  rm -rf "$scratch/origin" "$scratch/checkout" "$scratch/jobs"
  mkdir -p "$scratch/jobs"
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

jobs_published() {
  printf '{"total_count":3,"jobs":[{"name":"check","conclusion":"success"},{"name":"build","conclusion":"success"},{"name":"publish","conclusion":"success"}]}'
}

jobs_dispatch_legacy() {
  printf '{"total_count":2,"jobs":[{"name":"build","conclusion":"success"},{"name":"publish","conclusion":"success"}]}'
}

jobs_skipped_by_check() {
  printf '{"total_count":3,"jobs":[{"name":"check","conclusion":"success"},{"name":"build","conclusion":"skipped"},{"name":"publish","conclusion":"skipped"}]}'
}

jobs_all_skipped() {
  printf '{"total_count":3,"jobs":[{"name":"check","conclusion":"skipped"},{"name":"build","conclusion":"skipped"},{"name":"publish","conclusion":"skipped"}]}'
}

set_jobs() {
  local id="$1" body="$2" status="${3:-200}"
  printf '%s' "$body" >"$scratch/jobs/$id.json"
  printf '%s' "$status" >"$scratch/jobs/$id.status"
}

publish_run_json() {
  local id="$1" event="$2" conclusion="$3" title="$4" sha="$5"
  printf '{"id":%s,"event":"%s","head_branch":"main","conclusion":"%s","display_title":"%s","head_sha":"%s"}' \
    "$id" "$event" "$conclusion" "$title" "$sha"
}

publish_runs_list() {
  local items="" sep="" item
  for item in "$@"; do
    items+="${sep}${item}"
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
  if [[ ! -f "$scratch/jobs/100.json" ]]; then
    set_jobs 100 "$(jobs_published)"
  fi
  status=0
  said="$(cd "$scratch/checkout" && env PATH="$scratch/path:$PATH" CALLS="$scratch/calls" JOBS_DIR="$scratch/jobs" \
    GITHUB_OUTPUT="$scratch/output" GITHUB_REPOSITORY="jellyscale-org/octave-android" \
    GITHUB_REF="refs/heads/main" GITHUB_TOKEN="token-secret" \
    EVENT_NAME="workflow_run" HEAD_SHA="$head_sha" \
    PUBLISH_RUNS_BODY="$(publish_runs_list "$(publish_run_json 100 workflow_run success "publish-android-tv $base_sha" "$base_sha")")" \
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

# 4b. A tag named main pointing to an off-branch commit cannot pass the origin/main check.
make_repo
git -C "$scratch/origin" checkout -q --detach "$base_sha"
git -C "$scratch/origin" commit -qm "off branch tagged main" --allow-empty
tagged_sha="$(git -C "$scratch/origin" rev-parse HEAD)"
git -C "$scratch/origin" tag main "$tagged_sha"
git -C "$scratch/origin" checkout -q -
git -C "$scratch/checkout" fetch -q origin "refs/tags/main:refs/tags/main"
head_sha="$tagged_sha"
run_check
expect "tag named main: status" "$status" 1
expect_said "tag named main: reason" "not on origin's main"

# 5. Legacy workflow_dispatch baseline (no SHA in display_title, no check job) lets non-shipped diff skip.
make_repo
set_jobs 90 "$(jobs_dispatch_legacy)"
echo "more docs" >>"$scratch/origin/README.md"
echo "tv docs" >"$scratch/origin/app-tv/README.md"
echo "workflow" >"$scratch/origin/.github/workflows/publish-android-tv.yml"
echo "test" >"$scratch/origin/app-tv/src/test/FooTest.kt"
echo "debug" >"$scratch/origin/app-tv/src/debug/Debug.kt"
echo "spec" >"$scratch/origin/spec/contract/contract.json"
echo "script" >"$scratch/origin/app-tv/scripts/focus-gate.sh"
head_sha="$(commit_on_main "docs and dev only")"
run_check PUBLISH_RUNS_BODY="$(publish_runs_list "$(publish_run_json 90 workflow_dispatch success "publish-android-tv" "$base_sha")")"
expect "non-shipped: status" "$status" 0
expect "non-shipped: publish" "$publish_out" "false"
expect "non-shipped: skips ci check" "$steps" "runs jobs-90"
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
  expect "shipped $path: checked ci" "$steps" "runs jobs-100 ci-1"
done

# 8. Rename from shipped dir to non-shipped dir still publishes (--no-renames).
make_repo
git -C "$scratch/origin" mv app-tv/src/main/kotlin/Main.kt app-tv/src/debug/Main.kt
head_sha="$(commit_on_main "move out of main")"
run_check
expect "rename out of main: status" "$status" 0
expect "rename out of main: publish" "$publish_out" "true"

# 9. workflow_run whose run.head_sha drifted to a newer app commit is NOT trusted; display_title SHA is used.
make_repo
echo "app change" >>"$scratch/origin/app-tv/src/main/kotlin/Main.kt"
app_sha="$(commit_on_main "app commit")"
echo "docs" >>"$scratch/origin/README.md"
head_sha="$(commit_on_main "docs after app")"
run_check PUBLISH_RUNS_BODY="$(publish_runs_list "$(publish_run_json 100 workflow_run success "publish-android-tv $base_sha" "$app_sha")")"
expect "drifted run.head_sha: status" "$status" 0
expect "drifted run.head_sha: publish" "$publish_out" "true"
expect_said "drifted run.head_sha: names app file" "app-tv/src/main/kotlin/Main.kt"

# 10. Failed publish-android-tv run (ci.yml, build, or publish failed) for app commit A followed by docs B still publishes B.
make_repo
echo "app change" >>"$scratch/origin/app-tv/src/main/kotlin/Main.kt"
failed_app_sha="$(commit_on_main "app commit whose publish failed")"
echo "docs" >>"$scratch/origin/README.md"
head_sha="$(commit_on_main "docs after failed publish")"
run_check PUBLISH_RUNS_BODY="$(publish_runs_list \
  "$(publish_run_json 101 workflow_run failure "publish-android-tv $failed_app_sha" "$failed_app_sha")" \
  "$(publish_run_json 100 workflow_run success "publish-android-tv $base_sha" "$base_sha")")"
expect "after failed publish: status" "$status" 0
expect "after failed publish: publish" "$publish_out" "true"
expect_said "after failed publish: names app file" "app-tv/src/main/kotlin/Main.kt"

# 11. All-skipped publish-android-tv run (conclusion "success" from failed android.yml) is rejected.
make_repo
set_jobs 101 "$(jobs_all_skipped)"
echo "app change" >>"$scratch/origin/app-tv/src/main/kotlin/Main.kt"
skipped_app_sha="$(commit_on_main "app commit with failed android")"
echo "docs" >>"$scratch/origin/README.md"
head_sha="$(commit_on_main "docs after failed android")"
run_check PUBLISH_RUNS_BODY="$(publish_runs_list \
  "$(publish_run_json 101 workflow_run success "publish-android-tv $skipped_app_sha" "$skipped_app_sha")" \
  "$(publish_run_json 100 workflow_run success "publish-android-tv $base_sha" "$base_sha")")"
expect "after all-skipped run: status" "$status" 0
expect "after all-skipped run: publish" "$publish_out" "true"
expect "after all-skipped run: checked both jobs" "$steps" "runs jobs-101 jobs-100 ci-1"
expect_said "after all-skipped run: names app file" "app-tv/src/main/kotlin/Main.kt"

# 12. Genuinely skipped run (check succeeded, build and publish skipped) counts as covered.
make_repo
set_jobs 101 "$(jobs_skipped_by_check)"
echo "docs 1" >>"$scratch/origin/README.md"
docs1_sha="$(commit_on_main "docs 1")"
echo "docs 2" >>"$scratch/origin/README.md"
head_sha="$(commit_on_main "docs 2")"
run_check PUBLISH_RUNS_BODY="$(publish_runs_list \
  "$(publish_run_json 101 workflow_run success "publish-android-tv $docs1_sha" "$docs1_sha")" \
  "$(publish_run_json 100 workflow_run success "publish-android-tv $base_sha" "$base_sha")")"
expect "after genuine skip: status" "$status" 0
expect "after genuine skip: publish" "$publish_out" "false"
expect "after genuine skip: checked only newest" "$steps" "runs jobs-101"

# 13. Out-of-order runs pick the highest commit count ancestor, not the newest run ID.
make_repo
echo "app change" >>"$scratch/origin/app-tv/src/main/kotlin/Main.kt"
newer_app_sha="$(commit_on_main "newer app")"
echo "docs" >>"$scratch/origin/README.md"
head_sha="$(commit_on_main "docs after newer")"
set_jobs 102 "$(jobs_published)"
set_jobs 103 "$(jobs_published)"
run_check PUBLISH_RUNS_BODY="$(publish_runs_list \
  "$(publish_run_json 103 workflow_dispatch success "publish-android-tv $base_sha" "$base_sha")" \
  "$(publish_run_json 102 workflow_run success "publish-android-tv $newer_app_sha" "$newer_app_sha")")"
expect "out-of-order: status" "$status" 0
expect "out-of-order: publish" "$publish_out" "false"
expect "out-of-order: picked newer commit" "$steps" "runs jobs-102"

# 14. Publish runs API error or jobs API error -> publish anyway ("When unsure, publish").
make_repo
echo "docs" >>"$scratch/origin/README.md"
head_sha="$(commit_on_main "docs with API failure")"
run_check PUBLISH_RUNS_STATUS=500 PUBLISH_RUNS_BODY='{"message":"boom"}'
expect "publish runs API error: status" "$status" 0
expect "publish runs API error: publish" "$publish_out" "true"
expect_said "publish runs API error: notice" "could not be determined"

set_jobs 100 '{"message":"boom"}' 500
run_check
expect "jobs API error: status" "$status" 0
expect "jobs API error: publish" "$publish_out" "true"
expect_said "jobs API error: notice" "could not be determined"

# 15. ci failure stops with red and plain reason.
make_repo
echo "app" >>"$scratch/origin/app-tv/src/main/kotlin/Main.kt"
head_sha="$(commit_on_main "app with ci failure")"
run_check CI_BODY="$(ci_run "$head_sha" completed failure)"
expect "ci failure: status" "$status" 1
expect_said "ci failure: reason" "conclusion failure"

# 16. Missing ci run stops with red and plain reason.
run_check CI_BODY='{"workflow_runs":[]}'
expect "ci missing: status" "$status" 1
expect_said "ci missing: reason" "no ci workflow run"

# 17. ci API error stops with red and plain reason.
run_check CI_STATUS=500 CI_BODY='{"message":"boom"}'
expect "ci API error: status" "$status" 1
expect_said "ci API error: reason" "HTTP 500"

# 18. ci still running then succeeds -> waits and publishes.
run_check CI_BODY_FIRST="$(ci_run "$head_sha" in_progress "")" CI_BODY="$(ci_run "$head_sha" completed success)"
expect "ci wait: status" "$status" 0
expect "ci wait: publish" "$publish_out" "true"
expect "ci wait: polled twice" "$steps" "runs jobs-100 ci-1 ci-2"
expect "ci wait: slept once" "$(cat "$scratch/calls/sleeps")" "15"

# 19. ci stuck in_progress times out red.
run_check CI_BODY="$(ci_run "$head_sha" in_progress "")"
expect "ci timeout: status" "$status" 1
expect_said "ci timeout: reason" "did not finish within"

((failed == 0)) || exit 1
echo "check-publish-needed.sh tests passed."
