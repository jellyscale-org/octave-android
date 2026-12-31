#!/usr/bin/env bash
# What build-play-bundle.sh refuses and what it leaves behind, in a throwaway repository with stand-ins for Gradle, the
# JDK's tools and the bundle checks. Usage: test-build-play-bundle.sh
set -euo pipefail

scripts="$(cd "$(dirname "$0")" && pwd)"
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@example.invalid
export GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@example.invalid
checkout="$scratch/checkout"
play="$checkout/app-tv/build/outputs/play"
failed=0

stand_in() {
  mkdir -p "$(dirname "$1")"
  printf '#!/usr/bin/env bash\n%s\n' "$2" >"$1"
  chmod +x "$1"
}

stand_in "$scratch/java/bin/jarsigner" 'echo "${JARSIGNER_SAYS:-jar verified.}"'
stand_in "$scratch/java/bin/keytool" 'echo "Owner: ${SIGNER:-CN=Upload}"
echo "	 SHA256: AB:CD"'

# A checkout of a main that holds two commits, with an earlier run's bundles left in it.
fresh_checkout() {
  rm -rf "$scratch/origin" "$checkout"
  git init -q -b main "$scratch/origin"
  stand_in "$scratch/origin/app-tv/scripts/check-release-bundle.sh" 'echo "checked $2 at $3"
exit "${CHECK_EXIT:-0}"'
  stand_in "$scratch/origin/gradlew" 'echo "$*" >"$GRADLE_ARGUMENTS"
[[ -z ${OCTAVE_UPLOAD_SIGNING_PROPERTIES:-} ]] || echo "Gradle sees an upload key"
[[ ! -e app-tv/build/outputs/apk_from_bundle/release/app-tv-release-universal.apk ]] || echo "an earlier APK is there"
mkdir -p app-tv/build/outputs/bundle/release
echo bundle >app-tv/build/outputs/bundle/release/app-tv-release.aab
exit "${GRADLE_EXIT:-0}"'
  cp "$scripts/build-play-bundle.sh" "$scratch/origin/app-tv/scripts/"
  echo 'build/' >"$scratch/origin/.gitignore"
  git -C "$scratch/origin" add -A
  git -C "$scratch/origin" commit -qm first
  git -C "$scratch/origin" commit -qm second --allow-empty
  git clone -q "file://$scratch/origin" "$checkout"
  leave_earlier_bundles
}

leave_earlier_bundles() {
  local outputs="$checkout/app-tv/build/outputs"
  mkdir -p "$play" "$outputs/bundle/release" "$outputs/apk_from_bundle/release"
  touch "$play/octave-tv-11.aab" "$outputs/bundle/release/app-tv-release.aab" \
    "$outputs/apk_from_bundle/release/app-tv-release-universal.apk"
}

# Runs the script as the owner does; extra words are environment variables for this run, and option is passed on.
run() {
  status=0
  said="$(env JAVA_HOME="$scratch/java" GRADLE_ARGUMENTS="$scratch/arguments" \
    OCTAVE_UPLOAD_SIGNING_PROPERTIES=/somewhere/upload.properties "$@" \
    "$checkout/app-tv/scripts/build-play-bundle.sh" $option 2>&1)" || status=$?
}
option=""

bundles() {
  find "$checkout" -name '*.aab' | sed "s|^$checkout/||" | sort
}

expect() {
  [[ $2 == "$3" ]] && return 0
  echo "FAIL: $1: expected '$3', got '$2'; the script said: $said" >&2
  failed=1
}

expect_refusal() {
  local name="$1" reason="$2"
  expect "$name: status" "$status" 1
  [[ $said == *"No bundle: "*"$reason"* ]] || expect "$name: reason" "$said" "No bundle: … $reason"
  expect "$name: bundles left" "$(bundles)" ""
}

fresh_checkout
run OCTAVE_UPLOAD_SIGNING_PROPERTIES=
expect_refusal "no key named" "OCTAVE_UPLOAD_SIGNING_PROPERTIES"

fresh_checkout
echo change >>"$checkout/gradlew"
run
expect_refusal "a changed file" "uncommitted changes"

fresh_checkout
touch "$checkout/new-file"
run
expect_refusal "a new file" "uncommitted changes"
[[ $said == *"?? new-file"* ]] || expect "a new file: the file is named" "$said" "?? new-file"

fresh_checkout
git -C "$checkout" commit -qm branch --allow-empty
run
expect_refusal "a commit main does not have" "not on origin's main"

fresh_checkout
git -C "$scratch/origin" checkout -q --detach HEAD
git -C "$scratch/origin" commit -qm "off branch tagged main" --allow-empty
tagged_sha="$(git -C "$scratch/origin" rev-parse HEAD)"
git -C "$scratch/origin" tag main "$tagged_sha"
git -C "$scratch/origin" checkout -q -
git -C "$checkout" fetch -q origin "refs/tags/main:refs/tags/main"
git -C "$checkout" checkout -q --detach "$tagged_sha"
run
expect_refusal "a commit only a tag named main has" "not on origin's main"

fresh_checkout
rm -rf "$checkout"
git clone -q --depth 1 "file://$scratch/origin" "$checkout"
leave_earlier_bundles
run
expect_refusal "a shallow clone" "shallow"

fresh_checkout
git -C "$checkout" remote set-url origin "file://$scratch/nowhere"
run
expect_refusal "an unreachable origin" "cannot be fetched"

fresh_checkout
run GRADLE_EXIT=1
expect_refusal "a failed build" "the build failed"

fresh_checkout
run JARSIGNER_SAYS="jar is unsigned."
expect_refusal "an unsigned bundle" "not signed"

fresh_checkout
run JARSIGNER_SAYS="jar verified. Warning: This jar contains unsigned entries which have not been integrity-checked."
expect_refusal "a bundle with unsigned entries" "not signed"

fresh_checkout
run SIGNER="CN=Android Debug, O=Android, C=US"
expect_refusal "a debug key" "debug key"

fresh_checkout
run CHECK_EXIT=1
expect_refusal "failed checks" "release checks"

fresh_checkout
run
expect "a good run: status" "$status" 0
expect "a good run: bundles" "$(bundles)" "app-tv/build/outputs/play/octave-tv-21.aab"
[[ " $(cat "$scratch/arguments") " == *" -PoctaveVersionCode=21 "* ]] ||
  expect "a good run: version code given to Gradle" "$(cat "$scratch/arguments")" "-PoctaveVersionCode=21"
[[ $said == *"AB:CD"* ]] || expect "a good run: signer shown" "$said" "AB:CD"
[[ " $(cat "$scratch/arguments") " == *" --no-daemon "* ]] ||
  expect "a good run: no daemon keeps the passwords" "$(cat "$scratch/arguments")" "--no-daemon"
[[ $said != *"an earlier APK is there"* ]] || expect "a good run: earlier APK cleared" "$said" "no earlier APK"

# What the publish workflow builds: the same checks and version code, with no key and no signature.
option=--unsigned
fresh_checkout
run OCTAVE_UPLOAD_SIGNING_PROPERTIES= JARSIGNER_SAYS="jar is unsigned."
expect "unsigned: status" "$status" 0
expect "unsigned: bundles" "$(bundles)" "app-tv/build/outputs/play/octave-tv-21.aab"
[[ " $(cat "$scratch/arguments") " == *" -PoctaveVersionCode=21 "* ]] ||
  expect "unsigned: version code given to Gradle" "$(cat "$scratch/arguments")" "-PoctaveVersionCode=21"
[[ $said == *"app-tv-release-universal-unsigned.apk at 21"* ]] || expect "unsigned: what is checked" "$said" "the unsigned APK at 21"

fresh_checkout
run
[[ $said != *"Gradle sees an upload key"* ]] || expect "unsigned: a named key" "$said" "no key given to Gradle"

fresh_checkout
run CHECK_EXIT=1
expect_refusal "unsigned: failed checks" "release checks"

option=--unsinged
fresh_checkout
run
expect_refusal "a mistyped option" "unknown option"

((failed == 0)) || exit 1
echo "build-play-bundle.sh tests passed."
