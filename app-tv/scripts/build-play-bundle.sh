#!/usr/bin/env bash
# Builds the signed app bundle to upload to Google Play, checks it and leaves it in app-tv/build/outputs/play/. A run
# that fails leaves no bundle. The upload key is named by OCTAVE_UPLOAD_SIGNING_PROPERTIES (app-tv/README.md).
# With --unsigned, for the publish workflow, which signs in a job of its own, it takes no key and signs nothing.
# Usage: build-play-bundle.sh [--unsigned]
set -euo pipefail

cd "$(dirname "$0")/../.."
outputs=app-tv/build/outputs

stop() {
  echo "No bundle: $1" >&2
  exit 1
}

# Earlier outputs go first: no earlier bundle is left to upload by mistake, and the APK that is checked is the one made
# from this run's bundle.
rm -rf "$outputs/play" "$outputs/bundle/release" "$outputs/apk_from_bundle/release"
# A bundle stays only where a run that passed every check moves it.
trap 'rm -rf "$outputs/bundle/release" "$outputs/apk_from_bundle/release"' EXIT

# The commits of main up to this one, then a last digit for the form factor: 1 is Android TV. It rises with every
# commit, and Google Play takes a version code once only, so each upload needs a newer commit than the last.
version_code() {
  local changes commits
  [[ "$(git rev-parse --is-shallow-repository)" == false ]] ||
    stop "this is a shallow clone, so main's commits cannot be counted; run: git fetch --unshallow"
  changes="$(git status --porcelain --untracked-files=normal)" || stop "git status failed"
  [[ -z $changes ]] || stop "there are uncommitted changes; build from a clean checkout of main
$changes"
  # Fetch only the branch ref so a tag named main cannot satisfy the ancestry check.
  git fetch --quiet --no-tags origin refs/heads/main || stop "origin's main cannot be fetched"
  git merge-base --is-ancestor HEAD FETCH_HEAD || stop "this commit is not on origin's main"
  commits="$(git rev-list --count HEAD)" || stop "the commits cannot be counted"
  echo $((commits * 10 + 1))
}

unsigned=""
case "${1:-}" in
  "")
    [[ -n ${OCTAVE_UPLOAD_SIGNING_PROPERTIES:-} ]] ||
      stop "no upload key is named; set OCTAVE_UPLOAD_SIGNING_PROPERTIES to its properties file"
    ;;
  --unsigned)
    unsigned=-unsigned
    unset OCTAVE_UPLOAD_SIGNING_PROPERTIES
    ;;
  *) stop "unknown option $1" ;;
esac
code="$(version_code)"

# No configuration cache: it would keep the key's passwords inside the checkout. No daemon: it would keep them in a
# process that lives on after the build.
./gradlew --no-daemon --no-configuration-cache -PoctaveVersionCode="$code" \
  :app-tv:bundleRelease :app-tv:packageReleaseUniversalApk ||
  stop "the build failed; Gradle's message above says why"

bundle="$outputs/bundle/release/app-tv-release.aab"
apk="$outputs/apk_from_bundle/release/app-tv-release-universal$unsigned.apk"

check_signature() {
  local signature
  signature="$("${JAVA_HOME:?}/bin/jarsigner" -verify "$bundle")" || stop "the bundle's signature does not verify"
  [[ $signature == *"jar verified"* ]] || stop "the bundle is not signed"
  # jarsigner verifies, and exits 0, when a file was added after signing.
  [[ $signature != *"unsigned entries"* ]] || stop "part of the bundle is not signed"
}

keep_bundle() {
  mkdir -p "$outputs/play"
  mv "$bundle" "$outputs/play/octave-tv-$code.aab"
}

[[ -n $unsigned ]] || check_signature
app-tv/scripts/check-release-bundle.sh "$bundle" "$apk" "$code" || stop "the bundle failed the release checks"

if [[ -n $unsigned ]]; then
  keep_bundle
  echo "Unsigned: $outputs/play/octave-tv-$code.aab (version code $code)"
  exit 0
fi

certificate="$("$JAVA_HOME/bin/keytool" -printcert -jarfile "$bundle")" || stop "the signer cannot be read"
[[ $certificate != *"CN=Android Debug"* ]] || stop "the bundle is signed with a debug key"

keep_bundle
echo "Upload: $outputs/play/octave-tv-$code.aab (version code $code)"
echo "Signed with this certificate, which Play Console shows under Upload key certificate:"
grep 'SHA256:' <<<"$certificate"
