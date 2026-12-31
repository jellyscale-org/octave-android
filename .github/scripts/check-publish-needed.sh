#!/usr/bin/env bash
# Decides whether publish-android-tv.yml should build and publish the given commit, and writes publish=true|false and
# ref=<sha> to GITHUB_OUTPUT. Never publishes anything that is not on origin's main. On workflow_run, skips only when
# every file changed since the newest ancestor run of publish-android-tv.yml on main that actually published (or
# genuinely skipped with no shipped changes) is outside the shipped TV app; when unsure, publishes, and always confirms
# ci.yml succeeded for the commit before publishing.
# Needs GITHUB_OUTPUT, EVENT_NAME, GITHUB_REF, HEAD_SHA, GITHUB_REPOSITORY and (for workflow_run) GITHUB_TOKEN.
set -euo pipefail

output="${GITHUB_OUTPUT:?GITHUB_OUTPUT is not set}"
event_name="${EVENT_NAME:?EVENT_NAME is not set}"
github_ref="${GITHUB_REF:?GITHUB_REF is not set}"
head_sha="${HEAD_SHA:?HEAD_SHA is not set}"
repository="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is not set}"
ci_wait_seconds=360
ci_poll_seconds=15
max_job_checks=10

stop() {
  echo "::error::Not published: $1" >&2
  exit 1
}

write_output() {
  printf '%s=%s\n' "$1" "$2" >>"$output"
}

[[ $head_sha =~ ^[0-9a-f]{40}$ ]] || stop "HEAD_SHA is not a full commit hash"
[[ $repository =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]] || stop "GITHUB_REPOSITORY is not valid"
[[ $github_ref == "refs/heads/main" ]] || stop "only main can be published, not $github_ref"

# Fetch only the branch ref so a tag named main cannot satisfy the ancestry check.
git fetch --quiet --no-tags origin refs/heads/main || stop "origin's main cannot be fetched"
git cat-file -e "$head_sha^{commit}" 2>/dev/null || stop "commit $head_sha is not in this checkout"
git merge-base --is-ancestor "$head_sha" FETCH_HEAD || stop "commit $head_sha is not on origin's main"

if [[ $event_name == "workflow_dispatch" ]]; then
  echo "::notice::Manual run on main for $head_sha: building and publishing."
  write_output publish true
  write_output ref "$head_sha"
  exit 0
fi

[[ $event_name == "workflow_run" ]] || stop "unexpected event $event_name"
[[ -n ${GITHUB_TOKEN:-} ]] || stop "GITHUB_TOKEN is not set"

# call_github <what failed> <url>: writes the response body on stdout, or prints the reason on stderr and returns 1.
call_github() {
  local what="$1" url="$2" answer status reason
  answer="$(curl --silent --show-error --max-time 30 --write-out '\n%{http_code}' \
    -H "Accept: application/vnd.github+json" \
    -H "X-GitHub-Api-Version: 2022-11-28" \
    -H @<(printf 'Authorization: Bearer %s' "$GITHUB_TOKEN") \
    "$url")" || {
    echo "$what: no answer" >&2
    return 1
  }
  status="${answer##*$'\n'}"
  answer="${answer%$'\n'*}"
  if [[ $status != 2?? ]]; then
    reason="$(jq -r '.message // empty' <<<"$answer" 2>/dev/null)" || reason=""
    echo "$what (HTTP $status): ${reason:-no reason given}" >&2
    return 1
  fi
  printf '%s' "$answer"
}

is_non_shipped() {
  case "$1" in
    # Shipped source sets always publish, even for a markdown file inside assets.
    */src/main/* | */src/release/* | */src/signsIn/* | */src/withoutSampleFeatures/*) return 1 ;;
    AGENTS.md | ARCHITECTURE.md | CLAUDE.md | DESIGN.md | PRODUCT.md | README.md | SECURITY.md | LICENSE | .gitignore)
      return 0
      ;;
    app-tv/README.md) return 0 ;;
    .agents/* | .claude/*) return 0 ;;
    .github/dependabot.yml | .github/pull_request_template.md | .github/scripts/*) return 0 ;;
    .github/workflows/android.yml | .github/workflows/ci.yml | .github/workflows/publish-android-tv.yml) return 0 ;;
    scripts/* | spec/*) return 0 ;;
    app-tv/baselineprofile/src/*) return 0 ;;
    app-tv/src/test/* | app-tv/src/testDebug/* | app-tv/src/androidTest/* | app-tv/src/sharedTest/*) return 0 ;;
    app-tv/src/debug/* | app-tv/src/dogfood/* | app-tv/src/harness/* | app-tv/src/lab/*) return 0 ;;
    catalog/src/test/* | contract/src/test/* | design/src/test/* | playback/src/test/*) return 0 ;;
    player/src/test/* | player/src/androidTest/* | session/src/test/* | session/src/androidTest/*) return 0 ;;
    app-tv/scripts/export-launcher-icons.sh | app-tv/scripts/focus-gate.sh | app-tv/scripts/generate-samples.sh | \
    app-tv/scripts/install.sh | app-tv/scripts/make-grey-card.sh | app-tv/scripts/make-test-film.sh | \
    app-tv/scripts/make-vobsub.py | app-tv/scripts/test-*.sh)
      return 0
      ;;
    *) return 1 ;;
  esac
}

# GitHub marks a workflow run whose jobs were all skipped as conclusion "success", so inspect the run's jobs.
# A run counts as covered only when publish succeeded, or when check succeeded and every other job was skipped.
run_is_good() {
  local run_id="$1" jobs
  jobs="$(call_github "GitHub lists no jobs for run $run_id" \
    "https://api.github.com/repos/$repository/actions/runs/$run_id/jobs?per_page=100" 2>/dev/null)" || return 1
  jq -e '
    (.jobs | type == "array") and
    ((.total_count // (.jobs | length)) <= (.jobs | length)) and
    (
      any(.jobs[]; .name == "publish" and .conclusion == "success") or
      (
        any(.jobs[]; .name == "check" and .conclusion == "success") and
        any(.jobs[]; .name == "build" and .conclusion == "skipped") and
        any(.jobs[]; .name == "publish" and .conclusion == "skipped") and
        all(.jobs[] | select(.name != "check"); .conclusion == "skipped")
      )
    )
  ' <<<"$jobs" >/dev/null 2>&1
}

find_baseline_sha() {
  local runs run_id candidate count checked=0
  local -a entries=()
  runs="$(call_github "GitHub lists no publish runs" \
    "https://api.github.com/repos/$repository/actions/workflows/publish-android-tv.yml/runs?branch=main&status=completed&per_page=100")" ||
    return 1
  if ! jq -e '.workflow_runs | type == "array"' <<<"$runs" >/dev/null 2>&1; then
    echo "GitHub returned an unreadable publish run list" >&2
    return 1
  fi

  # For workflow_run, never trust run.head_sha (GitHub sets it to main's tip when queued); use run-name's SHA only.
  while IFS=$'\t' read -r run_id candidate; do
    [[ $run_id =~ ^[0-9]+$ ]] || continue
    [[ $candidate =~ ^[0-9a-f]{40}$ ]] || continue
    [[ $candidate != "$head_sha" ]] || continue
    git cat-file -e "$candidate^{commit}" 2>/dev/null || continue
    git merge-base --is-ancestor "$candidate" "$head_sha" 2>/dev/null || continue
    count="$(git rev-list --count "$candidate" 2>/dev/null)" || continue
    entries+=("$count"$'\t'"$run_id"$'\t'"$candidate")
  done < <(jq -r '
    .workflow_runs[]
    | select(.conclusion == "success" and .head_branch == "main")
    | .id as $id
    | (
        if .event == "workflow_run" then
          ((.display_title // "") | capture("^publish-android-tv (?<sha>[0-9a-f]{40})$")? | .sha) // empty
        elif .event == "workflow_dispatch" then
          ((.display_title // "") | capture("^publish-android-tv (?<sha>[0-9a-f]{40})$")? | .sha) // .head_sha
        else
          empty
        end
      ) as $sha
    | "\($id)\t\($sha)"
  ' <<<"$runs")

  if ((${#entries[@]} == 0)); then
    echo "no earlier successful publish run is an ancestor of $head_sha" >&2
    return 1
  fi

  while IFS=$'\t' read -r count run_id candidate; do
    if ((checked >= max_job_checks)); then
      echo "checked $max_job_checks publish runs without finding one that published or genuinely skipped" >&2
      return 1
    fi
    checked=$((checked + 1))
    if run_is_good "$run_id"; then
      printf '%s' "$candidate"
      return 0
    fi
  done < <(printf '%s\n' "${entries[@]}" | sort -t$'\t' -k1,1nr -k2,2nr)

  echo "no earlier publish run ancestor of $head_sha actually published or genuinely skipped" >&2
  return 1
}

needs_publish() {
  local prev reason path shipped_path="" changed_count=0
  if ! prev="$(find_baseline_sha 2>&1)"; then
    reason="$prev"
    echo "::notice::Publishing $head_sha because the last published or skipped commit could not be determined ($reason)."
    return 0
  fi

  local diff_file
  diff_file="$(mktemp)"
  if ! git diff --name-only --no-renames -z "$prev" "$head_sha" >"$diff_file"; then
    rm -f "$diff_file"
    echo "::notice::Publishing $head_sha because git diff from $prev failed."
    return 0
  fi

  while IFS= read -r -d '' path; do
    changed_count=$((changed_count + 1))
    if ! is_non_shipped "$path"; then
      shipped_path="$path"
      break
    fi
  done <"$diff_file"
  rm -f "$diff_file"

  if [[ -n $shipped_path ]]; then
    echo "::notice::Publishing $head_sha: shipped file changed since $prev ($shipped_path)."
    return 0
  fi

  if ((changed_count == 0)); then
    echo "::notice::Skipped: no files changed since $prev."
  else
    echo "::notice::Skipped: none of the $changed_count file(s) changed since $prev affect the shipped Android TV app."
  fi
  return 1
}

require_ci_passed() {
  local elapsed=0 answer run status conclusion
  while true; do
    if ! answer="$(call_github "GitHub lists no ci runs" \
      "https://api.github.com/repos/$repository/actions/workflows/ci.yml/runs?head_sha=$head_sha&event=push&branch=main&per_page=20" 2>&1)"; then
      stop "$answer"
    fi
    if ! jq -e '.workflow_runs | type == "array"' <<<"$answer" >/dev/null 2>&1; then
      stop "GitHub returned an unreadable ci run list"
    fi
    run="$(jq -c --arg sha "$head_sha" \
      '[.workflow_runs[] | select(.head_sha == $sha and .event == "push" and .head_branch == "main")] | sort_by(.id) | last // empty' \
      <<<"$answer")"
    [[ -n $run ]] || stop "no ci workflow run found for $head_sha"
    status="$(jq -r '.status // "unknown"' <<<"$run")"
    conclusion="$(jq -r '.conclusion // ""' <<<"$run")"
    if [[ $status == "completed" ]]; then
      [[ $conclusion == "success" ]] || stop "ci workflow for $head_sha finished with conclusion $conclusion"
      echo "ci workflow succeeded for $head_sha."
      return 0
    fi
    if ((elapsed >= ci_wait_seconds)); then
      stop "ci workflow for $head_sha did not finish within ${ci_wait_seconds}s (status: $status)"
    fi
    sleep "$ci_poll_seconds"
    elapsed=$((elapsed + ci_poll_seconds))
  done
}

if needs_publish; then
  require_ci_passed
  write_output publish true
  write_output ref "$head_sha"
else
  write_output publish false
  write_output ref "$head_sha"
fi
