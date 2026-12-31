#!/usr/bin/env bash
# Puts a signed bundle on Google Play's internal testing track from a GitHub Actions job, which signs in as itself:
# no Google key is stored. Does nothing when Google Play already holds this version or a newer one. Every call is made
# once. Needs id-token: write, WORKLOAD_IDENTITY_PROVIDER, PLAY_SERVICE_ACCOUNT and VERSION_CODE (app-tv/README.md).
# Usage: publish-play-bundle.sh <signed bundle>
set -euo pipefail

bundle="${1:?usage: publish-play-bundle.sh <signed bundle>}"
# Dedicated Android TV internal testing track. Google's tracks page names internal testing "qa"
# (https://developers.google.com/android-publisher/tracks), so "tv:qa" for Android TV,
# but edits/tracks returned "internal" and "tv:internal" for this app.
track=tv:internal
publisher=https://androidpublisher.googleapis.com
app=androidpublisher/v3/applications/cloud.jellyscale.octave

stop() {
  echo "::error::Not published: $1" >&2
  exit 1
}

# call <what failed> <curl arguments>: prints the answer, or stops with the reason the server gave.
call() {
  local what="$1" answer status reason
  shift
  answer="$(curl --silent --show-error --max-time 600 --write-out '\n%{http_code}' "$@")" || stop "$what: no answer"
  status="${answer##*$'\n'}"
  answer="${answer%$'\n'*}"
  if [[ $status != 2?? ]]; then
    reason="$(jq -r '.error_description // .error.message? // .message // empty' <<<"$answer" 2>/dev/null)" || reason=""
    [[ $reason != *"draft app"* ]] ||
      reason="$reason The app is still a draft in Play Console: upload by hand until it no longer is."
    stop "$what (HTTP $status): ${reason:-no reason given}"
  fi
  printf '%s' "$answer"
}

# The token goes in through a file descriptor, so that it is on no command line.
with_token() {
  local token="$1" what="$2"
  shift 2
  call "$what" -H @<(printf 'Authorization: Bearer %s' "$token") "$@"
}

for setting in ACTIONS_ID_TOKEN_REQUEST_URL ACTIONS_ID_TOKEN_REQUEST_TOKEN WORKLOAD_IDENTITY_PROVIDER \
  PLAY_SERVICE_ACCOUNT VERSION_CODE; do
  [[ -n ${!setting:-} ]] || stop "$setting is not set; see app-tv/README.md, Publish from GitHub Actions"
done
# The build job names it, and bash arithmetic runs a command written inside a value.
[[ $VERSION_CODE =~ ^[1-9][0-9]{0,9}$ ]] || stop "VERSION_CODE is not a version code"

# Workload Identity Federation: GitHub's identity token for this job, exchanged for a Google one, which is then
# exchanged for a short-lived token of the service account invited to Play Console.
identity="$(with_token "$ACTIONS_ID_TOKEN_REQUEST_TOKEN" "GitHub gives no identity token" \
  "$ACTIONS_ID_TOKEN_REQUEST_URL&audience=https://iam.googleapis.com/$WORKLOAD_IDENTITY_PROVIDER" | jq -r .value)"
federated="$(IDENTITY="$identity" jq -n '{
  grantType: "urn:ietf:params:oauth:grant-type:token-exchange",
  audience: "//iam.googleapis.com/\(env.WORKLOAD_IDENTITY_PROVIDER)",
  scope: "https://www.googleapis.com/auth/cloud-platform",
  requestedTokenType: "urn:ietf:params:oauth:token-type:access_token",
  subjectTokenType: "urn:ietf:params:oauth:token-type:jwt",
  subjectToken: env.IDENTITY
}' | call "Google refuses this workflow's identity" -H 'Content-Type: application/json' --data-binary @- \
  https://sts.googleapis.com/v1/token | jq -r .access_token)"
token="$(with_token "$federated" "Google gives no token for the service account" \
  -H 'Content-Type: application/json' \
  --data '{"scope":["https://www.googleapis.com/auth/androidpublisher"],"lifetime":"900s"}' \
  "https://iamcredentials.googleapis.com/v1/projects/-/serviceAccounts/$PLAY_SERVICE_ACCOUNT:generateAccessToken" |
  jq -r .accessToken)"

# Changes reach Google Play only when the edit is committed, at the end.
edit="$(with_token "$token" "Google Play opens no edit" -H 'Content-Type: application/json' --data '{}' \
  "$publisher/$app/edits" | jq -r .id)"
tracks="$(with_token "$token" "Google Play lists no tracks" "$publisher/$app/edits/$edit/tracks")"
jq -e --arg track "$track" 'any(.tracks[]?; .track == $track)' <<<"$tracks" >/dev/null ||
  stop "Google Play has no track $track; it has: $(jq -r '[.tracks[]?.track] | join(", ")' <<<"$tracks")"

# internal stays listed beside a dedicated Android TV track, where a TV bundle would then belong.
if [[ $track != tv:* ]] && jq -e 'any(.tracks[]?; .track | startswith("tv:"))' <<<"$tracks" >/dev/null; then
  stop "Google Play has a dedicated Android TV track; set track to tv:internal in app-tv/scripts/publish-play-bundle.sh"
fi

# The newest wins, whatever order the runs come in. A TV version code ends in 1 (app-tv/README.md).
newest="$(jq '[.tracks[]?.releases[]?.versionCodes[]? | tonumber | select(. % 10 == 1)] | max // 0' <<<"$tracks")"
if ((newest >= VERSION_CODE)); then
  echo "::notice::Skipped: Google Play already has version code $newest, and this commit's is $VERSION_CODE."
  exit 0
fi

uploaded="$(with_token "$token" "Google Play refuses the bundle" -H 'Content-Type: application/octet-stream' \
  --data-binary "@$bundle" "$publisher/upload/$app/edits/$edit/bundles?uploadType=media" | jq -r .versionCode)"
[[ $uploaded == "$VERSION_CODE" ]] ||
  stop "Google Play read version code $uploaded from the bundle, not $VERSION_CODE"
jq -n --arg track "$track" --arg code "$VERSION_CODE" \
  '{track: $track, releases: [{versionCodes: [$code], status: "completed"}]}' |
  with_token "$token" "Google Play refuses the release" -X PUT -H 'Content-Type: application/json' \
    --data-binary @- "$publisher/$app/edits/$edit/tracks/${track/:/%3A}" >/dev/null
# A commit would by default cancel a review in progress and send everything again.
with_token "$token" "Google Play does not take the release" --data '' \
  "$publisher/$app/edits/$edit:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW" >/dev/null
echo "::notice::Published version code $VERSION_CODE to internal testing."
