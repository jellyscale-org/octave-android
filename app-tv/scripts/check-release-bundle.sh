#!/usr/bin/env bash
# Checks the app bundle that is uploaded to Google Play, through the universal APK bundletool made from it (Gradle's
# :app-tv:packageReleaseUniversalApk). The bundle and the APK must come from the same build: their code, libraries,
# assets and profile are compared, not their manifests or resources. Usage: check-release-bundle.sh [bundle apk version-code]
set -euo pipefail

scripts="$(dirname "$0")"
outputs="$scripts/../build/outputs"
bundle="${1:-$outputs/bundle/release/app-tv-release.aab}"
apk="${2:-$outputs/apk_from_bundle/release/app-tv-release-universal-unsigned.apk}"
code="${3:-1}"
tools="${ANDROID_HOME:?}/build-tools/36.0.0"
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT

fail() {
  echo "FAIL: $1" >&2
  exit 1
}

# "name checksum" for each file of a zip.
checksums() {
  unzip -v "$1" | awk '$7 ~ /^[0-9a-f]{8}$/ { print $8, $7 }'
}

# The code, libraries and assets a device gets, under their names in an APK; bundletool puts the bundle's Baseline
# Profile among the assets.
checksums "$bundle" >"$scratch/bundle"
sed -n -e 's|^base/dex/||p' -e 's|^base/lib/|lib/|p' -e 's|^base/assets/|assets/|p' \
  -e 's|^BUNDLE-METADATA/com\.android\.tools\.build\.profiles/|assets/dexopt/|p' "$scratch/bundle" |
  sort -u >"$scratch/from-bundle"
checksums "$apk" >"$scratch/apk"
grep -E '^(classes[0-9]*\.dex |lib/|assets/)' "$scratch/apk" | sort -u >"$scratch/in-apk" ||
  fail "the APK holds no code"
diff "$scratch/from-bundle" "$scratch/in-apk" >&2 || fail "the APK was not made from this bundle"

# Play reads crash reports with the mapping and ships the profile, both from the bundle itself.
grep -q '^BUNDLE-METADATA/com\.android\.tools\.build\.profiles/baseline\.prof ' "$scratch/bundle" ||
  fail "the bundle holds no Baseline Profile"
unzip -p "$bundle" BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map >"$scratch/mapping.txt" ||
  fail "the bundle holds no R8 mapping"

"$tools/aapt2" dump badging "$apk" >"$scratch/badging"
grep -q "^package: .* versionCode='$code' " "$scratch/badging" || fail "the version code is not $code"

"$scripts/check-release-apk.sh" "$apk" "$scratch/mapping.txt"
