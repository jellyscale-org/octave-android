#!/usr/bin/env bash
# Decides whether publish-android-tv.yml should build and publish the given commit, and writes publish=true|false and
# ref=<sha> to GITHUB_OUTPUT. Never publishes anything that is not on origin's main. On workflow_run, skips only when
# every file changed since the previous passing android.yml push run on main is outside the shipped TV app; when unsure,
# publishes, and always confirms ci.yml succeeded for the commit before publishing.
# Needs GITHUB_OUTPUT, EVENT_NAME, GITHUB_REF, HEAD_SHA, GITHUB_REPOSITORY and (for workflow_run) GITHUB_TOKEN.
set -euo pipefail

output="${GITHUB_OUTPUT:?GITHUB_OUTPUT is not set}"
event_name="${EVENT_NAME:?EVENT_NAME is not set}"
github_ref="${GITHUB_REF:?GITHUB_REF is not set}"
head_sha="${HEAD_SHA:?HEAD_SHA is not set}"
repository="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is not set}"
ci_wait_seconds=360
ci_poll_seconds=15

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

git fetch --quiet origin main || stop "origin's main cannot be fetched"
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

find_previous_android_sha() {
  local runs candidate
  runs="$(call_github "GitHub lists no android runs" \
    "https://api.github.com/repos/$repository/actions/workflows/android.yml/runs?event=push&branch=main&status=completed&per_page=100")" ||
    return 1
  if ! jq -e '.workflow_runs | type == "array"' <<<"$runs" >/dev/null 2>&1; then
    echo "GitHub returned an unreadable android run list" >&2
    return 1
  fi
  while IFS= read -r candidate; do
    [[ $candidate =~ ^[0-9a-f]{40}$ ]] || continue
    [[ $candidate != "$head_sha" ]] || continue
    git cat-file -e "$candidate^{commit}" 2>/dev/null || continue
    if git merge-base --is-ancestor "$candidate" "$head_sha" 2>/dev/null; then
      printf '%s' "$candidate"
      return 0
    fi
  done < <(jq -r '.workflow_runs[] | select(.conclusion == "success" and .event == "push" and .head_branch == "main") | .head_sha' <<<"$runs")
  echo "no earlier passing android run is an ancestor of $head_sha" >&2
  return 1
}

needs_publish() {
  local prev reason path changed_count=0
  if ! prev="$(find_previous_android_sha 2>&1)"; then
    reason="$prev"
    echo "::notice::Publishing $head_sha because the previous passing android run could not be determined ($reason)."
    return 0
  fi

  local diff_file shipped_path=""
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
  local elapsed=0 answer run status conclusion reason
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
