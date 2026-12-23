#!/usr/bin/env bash
# What the build does with an upload key: signs the bundle with a good one, and with one it cannot use says plainly why
# and leaves no bundle. Runs the real Gradle build with a throwaway key it makes outside the checkout.
# Usage: test-upload-signing.sh
set -euo pipefail

cd "$(dirname "$0")/../.."
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT
bundle=app-tv/build/outputs/bundle/release/app-tv-release.aab
failed=0

# Made here and never on a command line: keytool reads it from the environment.
THROWAWAY_PASSWORD="throwaway$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"
export THROWAWAY_PASSWORD
"${JAVA_HOME:?}/bin/keytool" -genkeypair -keystore "$scratch/upload.jks" -alias upload -keyalg RSA -keysize 2048 \
  -validity 2 -dname 'CN=Throwaway upload key' -storepass:env THROWAWAY_PASSWORD -keypass:env THROWAWAY_PASSWORD

name_key() {
  printf 'storeFile=upload.jks\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' "$1" "$2" "$3" \
    >"$scratch/upload.properties"
}

build() {
  rm -f "$bundle"
  status=0
  said="$(OCTAVE_UPLOAD_SIGNING_PROPERTIES="$scratch/upload.properties" \
    ./gradlew --max-workers=4 --no-configuration-cache "$@" :app-tv:bundleRelease 2>&1)" || status=$?
}

fail() {
  printf 'FAIL: %s\n%s\n' "$1" "$said" >&2
  failed=1
}

expect_refusal() {
  local name="$1" reason="$2"
  ((status != 0)) || fail "$name: the build passed"
  [[ $said == *"$reason"* ]] || fail "$name: the reason '$reason' was not given"
  [[ $said != *"$THROWAWAY_PASSWORD"* && $said != *"$scratch"* ]] || fail "$name: a password or a path was printed"
  [[ ! -e $bundle ]] || fail "$name: a bundle was left"
}

name_key "$THROWAWAY_PASSWORD" upload "$THROWAWAY_PASSWORD"
build -PoctaveVersionCode=1
if ((status != 0)); then
  fail "a good key: the build failed"
elif [[ "$("$JAVA_HOME/bin/jarsigner" -verify "$bundle")" != *"jar verified"* ]]; then
  fail "a good key: the bundle is not signed"
fi
if grep -rqaF "$THROWAWAY_PASSWORD" app-tv/build .gradle; then
  fail "a good key: a password was written into the checkout"
fi

build
expect_refusal "no version code" "no version code"

name_key wrong-password upload "$THROWAWAY_PASSWORD"
build -PoctaveVersionCode=1
expect_refusal "a wrong store password" "storePassword does not open storeFile"

name_key "$THROWAWAY_PASSWORD" nobody "$THROWAWAY_PASSWORD"
build -PoctaveVersionCode=1
expect_refusal "a wrong alias" "keyAlias names no key in storeFile"

name_key "$THROWAWAY_PASSWORD" upload wrong-password
build -PoctaveVersionCode=1
expect_refusal "a wrong key password" "keyPassword does not open the key"

((failed == 0)) || exit 1
echo "Upload signing tests passed."
