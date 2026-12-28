#!/usr/bin/env bash
# Signs, in place, the unsigned bundle the publish workflow's build job made and checked, then checks the signature and
# the signer. The key and its password come from the environment, never a command line, and the key's file is removed
# before this ends. Needs JAVA_HOME, BUNDLE_SHA256, UPLOAD_KEYSTORE_BASE64, UPLOAD_KEY_PASSWORD and
# UPLOAD_CERTIFICATE_SHA256 (app-tv/README.md). Usage: sign-play-bundle.sh <bundle>
set -euo pipefail

bundle="${1:?usage: sign-play-bundle.sh <bundle>}"
jdk="${JAVA_HOME:?}/bin"

stop() {
  echo "::error::Not published: $1" >&2
  exit 1
}

for setting in BUNDLE_SHA256 UPLOAD_KEYSTORE_BASE64 UPLOAD_KEY_PASSWORD UPLOAD_CERTIFICATE_SHA256; do
  [[ -n ${!setting:-} ]] || stop "$setting is not set; see app-tv/README.md, Publish from GitHub Actions"
done

[[ "$(sha256sum "$bundle" | cut -d' ' -f1)" == "$BUNDLE_SHA256" ]] ||
  stop "this is not the bundle the build job checked"

umask 077
key="$(mktemp "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/upload-key.XXXXXX")"
trap 'rm -f "$key"' EXIT
printf '%s' "$UPLOAD_KEYSTORE_BASE64" | base64 -d >"$key" 2>/dev/null || stop "UPLOAD_KEYSTORE_BASE64 is not base64"
"$jdk/jarsigner" -keystore "$key" -storepass:env UPLOAD_KEY_PASSWORD -keypass:env UPLOAD_KEY_PASSWORD \
  "$bundle" upload >/dev/null 2>&1 ||
  stop "the bundle could not be signed; check that UPLOAD_KEYSTORE_BASE64 holds upload.jks and UPLOAD_KEY_PASSWORD its password"
rm -f "$key"

signature="$("$jdk/jarsigner" -verify "$bundle")" || stop "the bundle's signature does not verify"
# jarsigner verifies, and exits 0, when part of a file is not signed.
[[ $signature == *"jar verified"* && $signature != *"unsigned entries"* ]] || stop "the bundle is not wholly signed"
certificate="$("$jdk/keytool" -printcert -jarfile "$bundle")" || stop "the signer cannot be read"
signers="$(sed -n 's/^[[:space:]]*SHA256: //p' <<<"$certificate")"
expected="${UPLOAD_CERTIFICATE_SHA256//[[:space:]]/}"
[[ ${signers^^} == "${expected^^}" ]] ||
  stop "the bundle is not signed by the certificate UPLOAD_CERTIFICATE_SHA256 names, and by it alone"
echo "Signed by the upload certificate."
