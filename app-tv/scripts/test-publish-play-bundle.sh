#!/usr/bin/env bash
# What the publish workflow's two scripts do and refuse: signing with the real JDK tools and throwaway keys, and
# publishing with a stand-in for curl that answers as GitHub and Google do. Usage: test-publish-play-bundle.sh
set -euo pipefail

scripts="$(cd "$(dirname "$0")" && pwd)"
jdk="${JAVA_HOME:?}/bin"
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT
failed=0

expect() {
  [[ $2 == "$3" ]] && return 0
  echo "FAIL: $1: expected '$3', got '$2'; the script said: $said" >&2
  failed=1
}

expect_said() {
  [[ $said == *"$2"* ]] || expect "$1" "$said" "… $2 …"
}

stand_in() {
  mkdir -p "$(dirname "$1")"
  printf '#!/usr/bin/env bash\n%s\n' "$2" >"$1"
  chmod +x "$1"
}

# Signing. Made here and never on a command line: keytool reads the password from the environment.
password="throwaway$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"
export password
"$jdk/keytool" -genkeypair -keystore "$scratch/upload.jks" -alias upload -keyalg RSA -keysize 2048 \
  -validity 2 -dname 'CN=Throwaway upload key' -storepass:env password -keypass:env password
fingerprint="$("$jdk/keytool" -list -v -keystore "$scratch/upload.jks" -storepass:env password |
  sed -n 's/^[[:space:]]*SHA256: //p')"

mkdir "$scratch/content"
echo code >"$scratch/content/classes.dex"
"$jdk/jar" --create --no-manifest --file "$scratch/unsigned.aab" -C "$scratch/content" .

# The real tools, with their arguments written down.
for tool in jarsigner keytool; do
  stand_in "$scratch/java/bin/$tool" "echo \"\$*\" >>'$scratch/java-arguments'
exec '$jdk/$tool' \"\$@\""
done

# Extra words are environment variables for this run.
sign() {
  rm -rf "$scratch/runner" "$scratch/java-arguments"
  mkdir "$scratch/runner"
  cp "$scratch/unsigned.aab" "$scratch/bundle.aab"
  status=0
  said="$(env JAVA_HOME="$scratch/java" RUNNER_TEMP="$scratch/runner" \
    BUNDLE_SHA256="$(sha256sum "$scratch/unsigned.aab" | cut -d' ' -f1)" \
    UPLOAD_KEYSTORE_BASE64="$(base64 <"$scratch/upload.jks")" UPLOAD_KEY_PASSWORD="$password" \
    UPLOAD_CERTIFICATE_SHA256="$fingerprint" "$@" \
    "$scripts/sign-play-bundle.sh" "$scratch/bundle.aab" 2>&1)" || status=$?
}

expect_nothing_left() {
  expect "$1: key files left" "$(find "$scratch/runner" -type f)" ""
  [[ $said != *"$password"* ]] || expect "$1: password printed" "yes" "no"
}

expect_sign_refusal() {
  local name="$1" reason="$2"
  expect "$name: status" "$status" 1
  expect_said "$name: reason" "Not published: "
  expect_said "$name: reason" "$reason"
  expect_nothing_left "$name"
}

sign
expect "signing: status" "$status" 0
expect "signing: signature" "$("$jdk/jarsigner" -verify "$scratch/bundle.aab" | grep -c 'jar verified')" 1
expect "signing: signer" "$("$jdk/keytool" -printcert -jarfile "$scratch/bundle.aab" |
  sed -n 's/^[[:space:]]*SHA256: //p')" "$fingerprint"
expect_nothing_left "signing"
[[ $(cat "$scratch/java-arguments") != *"$password"* ]] || expect "signing: password on a command line" "yes" "no"

sign UPLOAD_KEY_PASSWORD=wrong-password
expect_sign_refusal "a wrong password" "could not be signed"

sign UPLOAD_KEYSTORE_BASE64='not base64!'
expect_sign_refusal "a key that is not base64" "not base64"

sign UPLOAD_CERTIFICATE_SHA256="00:11"
expect_sign_refusal "another signer" "UPLOAD_CERTIFICATE_SHA256"

sign BUNDLE_SHA256=0000
expect_sign_refusal "another bundle" "not the bundle"
expect "another bundle: left unsigned" "$(cmp "$scratch/unsigned.aab" "$scratch/bundle.aab" && echo same)" same

for setting in UPLOAD_KEYSTORE_BASE64 UPLOAD_KEY_PASSWORD UPLOAD_CERTIFICATE_SHA256 BUNDLE_SHA256; do
  sign "$setting="
  expect_sign_refusal "no $setting" "$setting is not set"
done

# Publishing. The stand-in names each call by its URL, writes down what it was given and answers.
stand_in "$scratch/path/curl" 'url="${!#}"
case $url in
  *audience=*) step=github answer="{\"value\":\"github-secret\"}" ;;
  https://sts.googleapis.com/*) step=sts answer="{\"access_token\":\"federated-secret\"}" ;;
  *:generateAccessToken) step=account answer="{\"accessToken\":\"play-secret\"}" ;;
  */edits) step=edit answer="{\"id\":\"e1\"}" ;;
  */edits/e1/tracks) step=tracks answer="${TRACKS:-}" ;;
  */bundles\?uploadType=media) step=upload answer="{\"versionCode\":${UPLOADED:-5381}}" ;;
  */tracks/*) step=track answer="{}" ;;
  *:commit\?*) step=commit answer="{}" ;;
  *) step=unknown answer="{}" ;;
esac
echo "$step" >>"$CALLS/steps"
printf "%s\n" "$*" >>"$CALLS/arguments"
for argument; do
  case $argument in
    @-) cat >>"$CALLS/$step.body" ;;
    @/dev/*) cat "${argument#@}" >>"$CALLS/$step.header" ;;
  esac
done
[[ $step != "${NO_ANSWER:-}" ]] || exit 28
if [[ $step == "${REFUSE:-}" ]]; then
  printf "%s\n403" "$REFUSAL"
else
  printf "%s\n200" "$answer"
fi'

all_steps="github sts account edit tracks upload track commit"
released() {
  printf '{"tracks":[{"track":"production"},{"track":"beta"},{"track":"alpha"},{"track":"internal"},{"track":"tv:beta"},{"track":"tv:internal","releases":[{"versionCodes":["%s"],"status":"completed"}]},{"track":"tv:production"}]}' "$1"
}

publish() {
  rm -rf "$scratch/calls"
  mkdir "$scratch/calls"
  status=0
  said="$(env PATH="$scratch/path:$PATH" CALLS="$scratch/calls" TRACKS="$(released 5371)" VERSION_CODE=5381 \
    ACTIONS_ID_TOKEN_REQUEST_URL='https://github.invalid/token?api=2' ACTIONS_ID_TOKEN_REQUEST_TOKEN=runner-secret \
    WORKLOAD_IDENTITY_PROVIDER=projects/1/locations/global/workloadIdentityPools/p/providers/q \
    PLAY_SERVICE_ACCOUNT=publisher@example.iam.gserviceaccount.com "$@" \
    "$scripts/publish-play-bundle.sh" "$scratch/bundle.aab" 2>&1)" || status=$?
  steps="$(cat "$scratch/calls/steps" 2>/dev/null | tr '\n' ' ')" || true
  steps="${steps% }"
}

expect_no_secret() {
  [[ $said != *-secret* ]] || expect "$1: a token printed" "yes" "no"
  [[ $(cat "$scratch/calls/arguments" 2>/dev/null) != *-secret* ]] || expect "$1: a token on a command line" "yes" "no"
}

expect_publish_refusal() {
  local name="$1" reason="$2" reached="$3"
  expect "$name: status" "$status" 1
  expect_said "$name: reason" "Not published: "
  expect_said "$name: reason" "$reason"
  expect "$name: calls" "$steps" "$reached"
  expect_no_secret "$name"
}

publish
expect "a publish: status" "$status" 0
expect "a publish: calls, none repeated" "$steps" "$all_steps"
expect "a publish: release" "$(jq -c . "$scratch/calls/track.body")" \
  '{"track":"tv:internal","releases":[{"versionCodes":["5381"],"status":"completed"}]}'
[[ $(cat "$scratch/calls/arguments") == *"/tracks/tv%3Ainternal"* ]] ||
  expect "a publish: track URL" "$(cat "$scratch/calls/arguments")" "… /tracks/tv%3Ainternal …"
expect "a publish: signed in to Google Play" "$(cat "$scratch/calls/upload.header")" "Authorization: Bearer play-secret"
[[ $(cat "$scratch/calls/arguments") == *'"scope":["https://www.googleapis.com/auth/androidpublisher"]'* ]] ||
  expect "a publish: scope asked" "$(cat "$scratch/calls/arguments")" "… the Google Play scope alone …"
expect_said "a publish: says what" "Published version code 5381"
[[ $(cat "$scratch/calls/arguments") == *"e1:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW"* ]] ||
  expect "a publish: commit" "$(cat "$scratch/calls/arguments")" "… ERROR_IF_IN_REVIEW …"
expect_no_secret "a publish"

for held in 5381 5391; do
  publish TRACKS="$(released "$held")"
  expect "Google Play holds $held: status" "$status" 0
  expect "Google Play holds $held: calls" "$steps" "github sts account edit tracks"
  expect_said "Google Play holds $held: says so" "Skipped"
done

# A phone app sharing the ID ends its version codes in another digit, which says nothing about the TV app.
publish TRACKS="$(released 9002)"
expect "a phone version code: calls" "$steps" "$all_steps"

publish REFUSE=sts REFUSAL='{"error":"unauthorized_client","error_description":"The condition rejected it."}'
expect_publish_refusal "a refused identity" "The condition rejected it." "github sts"

publish REFUSE=commit \
  REFUSAL='{"error":{"message":"Only releases with status draft may be created on draft app."}}'
expect_publish_refusal "a draft app" "Only releases with status draft" "$all_steps"
expect_said "a draft app: explained" "still a draft in Play Console"

publish NO_ANSWER=upload
expect_publish_refusal "no answer" "no answer" "github sts account edit tracks upload"

publish TRACKS='{"tracks":[{"track":"production"},{"track":"internal"}]}'
expect_publish_refusal "another track name" "production, internal" "github sts account edit tracks"

publish TRACKS='{"tracks":[{"track":"production"},{"track":"beta"},{"track":"alpha"},{"track":"internal"},{"track":"tv:beta"},{"track":"tv:production"}]}'
expect_publish_refusal "a missing dedicated TV internal track" \
  "has no track tv:internal; it has: production, beta, alpha, internal, tv:beta, tv:production" \
  "github sts account edit tracks"

publish UPLOADED=5391
expect_publish_refusal "another version code" "5391" "github sts account edit tracks upload"

# The build job names the version code, and bash arithmetic runs a command written inside one.
publish VERSION_CODE="PATH[\$(touch '$scratch/injected'; echo 0)]"
expect_publish_refusal "a command as the version code" "VERSION_CODE is not a version code" ""
[[ ! -e $scratch/injected ]] || expect "a command as the version code: not run" "it ran" "it did not run"

for code in 0 05381 -1 '5381 ' 53810000000; do
  publish VERSION_CODE="$code"
  expect_publish_refusal "version code '$code'" "VERSION_CODE is not a version code" ""
done

for setting in WORKLOAD_IDENTITY_PROVIDER PLAY_SERVICE_ACCOUNT VERSION_CODE ACTIONS_ID_TOKEN_REQUEST_URL; do
  publish "$setting="
  expect_publish_refusal "no $setting" "$setting is not set" ""
done

((failed == 0)) || exit 1
echo "Publish tests passed."
