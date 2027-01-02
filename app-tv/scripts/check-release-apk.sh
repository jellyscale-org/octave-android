#!/usr/bin/env bash
# Checks what the built release APK actually holds. The dogfood APK, which differs from release only in its ID and name,
# is checked by giving both. Usage: check-release-apk.sh [apk [mapping [id name]]]
set -euo pipefail

outputs="$(dirname "$0")/../build/outputs"
apk="${1:-$outputs/apk/release/app-tv-release-unsigned.apk}"
mapping="${2:-$outputs/mapping/release/mapping.txt}"
id="${3:-cloud.jellyscale.octave}"
name="${4:-Octave}"
tools="${ANDROID_HOME:?}/build-tools/36.0.0"
scratch="$(mktemp -d)"
trap 'rm -rf "$scratch"' EXIT

failed=0
fail() {
  echo "FAIL: $1" >&2
  failed=1
}

# Dumps go to files so that a failed read stops the script instead of looking like "nothing found".
"$tools/aapt2" dump badging "$apk" >"$scratch/badging"
"$tools/aapt2" dump xmltree "$apk" --file AndroidManifest.xml >"$scratch/manifest"
unzip -Z1 "$apk" >"$scratch/entries"
unzip -p "$apk" 'classes*.dex' >"$scratch/dex"
package="$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" "$scratch/badging")"

# Google Play keeps the ID for good. The leanback launcher, the banner and no need of a touchscreen are what it asks of
# a TV app.
check_identity() {
  [[ $package == "$id" ]] || fail "the application ID is $package, not $id"
  grep -qxF "application-label:'$name'" "$scratch/badging" || fail "the name is not $name"
  grep -q "^application: .* banner='res/" "$scratch/badging" || fail "no banner"
  grep -q "^leanback-launchable-activity:" "$scratch/badging" || fail "no TV launcher activity"
  grep -qF "uses-feature: name='android.software.leanback'" "$scratch/badging" || fail "leanback is not required"
  grep -qF "uses-feature-not-required: name='android.hardware.touchscreen'" "$scratch/badging" ||
    fail "a touchscreen is required"
}

check_debuggable() {
  if grep -q '^application-debuggable' "$scratch/badging"; then
    fail "the APK is debuggable"
  fi
}

# A new permission is added here, with the change that needs it. INTERNET signs in to the viewer's own server;
# ACCESS_NETWORK_STATE tells an offline TV from an unreachable server.
check_permissions() {
  local unexpected
  sed -n "s/^uses-permission[^:]*: name='\([^']*\)'.*/\1/p" "$scratch/badging" >"$scratch/permissions"
  unexpected="$(grep -vxF \
    -e "$package.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" \
    -e "android.permission.INTERNET" \
    -e "android.permission.ACCESS_NETWORK_STATE" \
    "$scratch/permissions" || true)"
  [[ -z $unexpected ]] || fail "unexpected permissions: $unexpected"
  grep -qxF "android.permission.INTERNET" "$scratch/permissions" || fail "no INTERNET permission, so it can't sign in"
}

# Besides the launcher activity, only the profile receiver, which adb and the system alone may call (DUMP), and the
# media session library's empty activity that only the Bluetooth system app may start (BLUETOOTH_PRIVILEGED), for its
# check of media apps on Android 16 and 17.
# Any exported value but a literal false counts as exported.
check_exported() {
  local unexpected
  awk '
    $1 == "E:" { element = $2; name = ""; permission = "none" }
    /android:name\(/ && name == "" { split($0, quoted, "\""); name = quoted[2] }
    /android:permission\(/ { split($0, quoted, "\""); permission = quoted[2] }
    /android:exported\(/ && !/\)=false$/ { print element, name, permission }
  ' "$scratch/manifest" >"$scratch/exported"
  unexpected="$(grep -vxF \
    -e "activity dev.octave.tv.MainActivity none" \
    -e "receiver androidx.profileinstaller.ProfileInstallReceiver android.permission.DUMP" \
    -e "activity androidx.media3.session.BluetoothValidationActivity android.permission.BLUETOOTH_PRIVILEGED" \
    "$scratch/exported" || true)"
  [[ -z $unexpected ]] || fail "unexpected exported components (element, name, permission): $unexpected"
}

# Proves only that the libraries' Baseline Profiles are packaged; the app has none of its own yet.
check_profile() {
  local file
  for file in assets/dexopt/baseline.prof assets/dexopt/baseline.profm; do
    grep -qxF "$file" "$scratch/entries" || fail "$file is not packaged"
  done
  grep -qF '="androidx.profileinstaller.ProfileInstallerInitializer"' "$scratch/manifest" ||
    fail "nothing installs the Baseline Profile at start"
}

check_native_libraries() {
  local abis library alignments alignment
  "$tools/zipalign" -c -P 16 4 "$apk" || fail "the APK is not zip-aligned for 16 KB pages"

  abis="$(sed -n 's|^lib/\([^/]*\)/.*|\1|p' "$scratch/entries" | sort -u | xargs)"
  [[ $abis == "arm64-v8a armeabi-v7a" ]] || fail "the ABIs must be arm64-v8a and armeabi-v7a, found: ${abis:-none}"
  [[ "$(sed -n 's|^lib/arm64-v8a/||p' "$scratch/entries" | sort)" == "$(sed -n 's|^lib/armeabi-v7a/||p' "$scratch/entries" | sort)" ]] ||
    fail "the two ABIs do not hold the same libraries"

  # 16 KB pages exist on 64-bit devices only.
  sed -n '/^lib\/arm64-v8a\//p' "$scratch/entries" >"$scratch/libraries"
  while read -r library; do
    unzip -p "$apk" "$library" >"$scratch/library.so"
    alignments="$(readelf -lW "$scratch/library.so" | awk '$1 == "LOAD" { print $NF }')"
    [[ -n $alignments ]] || fail "$library has no loadable segment"
    for alignment in $alignments; do
      ((alignment >= 0x4000)) || fail "$library is aligned to $alignment, less than 16 KB"
    done
  done <"$scratch/libraries"
}

# R8 renames classes, so their real names are read from the mapping of this same build.
check_debug_tooling() {
  local map_id apk_ids found
  if grep -q 'DebugProbesKt.bin' "$scratch/entries"; then
    fail "the coroutine debug probes are packaged"
  fi
  if [[ ! -f $mapping ]]; then
    fail "no R8 mapping, so this is not a shrunk release build"
    return
  fi
  map_id="$(sed -n 's/^# pg_map_id: //p' "$mapping")"
  apk_ids="$(grep -ao '"pg-map-id":"[0-9a-f]*"' "$scratch/dex" | sort -u || true)"
  [[ $apk_ids == "\"pg-map-id\":\"$map_id\"" ]] || fail "the R8 mapping is not from this APK's build"
  found="$(grep -m 3 -E 'androidx\.compose\.ui\.tooling\.([A-Z]|data\.|animation\.)|leakcanary\.|com\.chuckerteam\.|com\.facebook\.(flipper|stetho)\.|okhttp3\.logging\.' "$mapping" || true)"
  [[ -z $found ]] || fail "debug tooling is in the APK: $found"
}

# The sample (its titles, pictures, Sample features and test film) and the contract's example answers are for debug
# builds only. Their words are their own, so finding one finds the sample, whatever R8 named or merged.
check_samples() {
  local found
  found="$(grep -E '^assets/(contract\.json|sample-art/|test-films/)' "$scratch/entries" | head -3 || true)"
  [[ -z $found ]] || fail "sample files are packaged: $found"
  if [[ -f $mapping ]]; then
    found="$(grep -m 3 -E '^dev\.octave\.tv\.(library\.(SampleLibrary|ContractExamples)|sample\.(SampleHomeData|SampleGridData|SampleTitlePages)) ->' "$mapping" || true)"
    [[ -z $found ]] || fail "the sample is in the APK: $found"
  fi
  if grep -aqE 'Nine Winters North|Saltmarsh Radio|Ingrid Hale' "$scratch/dex"; then
    fail "the sample's titles or Sample features are in the APK"
  fi
}

# Release signs in by approval to the viewer's own server. The stand-in sign-in, the debug build's sign-in to a
# development server and its ways to open are for debug builds only. The stand-in's codes are its own, so finding one
# finds it, whatever R8 named or merged.
check_sign_in() {
  if [[ -f $mapping ]] && grep -qE '^dev\.octave\.tv\.signin\.(FakeTvSignIn|ThisComputerOnly) ->' "$mapping"; then
    fail "the stand-in sign-in or the sign-in to a development server is in the APK"
  fi
  if grep -aqF 'BDFG-HJKL' "$scratch/dex"; then
    fail "the stand-in sign-in's codes are in the APK"
  fi
  if grep -aqE 'dev\.octave\.tv\.(signin|library|home)' "$scratch/dex"; then
    fail "the debug build's ways to open are in the APK"
  fi
  if [[ -f $mapping ]] && ! grep -qE '^dev\.octave\.session\.ApprovalSignIn ->' "$mapping"; then
    fail "the sign-in by approval is not in the APK"
  fi
  "$tools/aapt2" dump resources "$apk" >"$scratch/resources"
  if ! grep -qE 'string/sign_in_(busy_title|code_spoken)\b' "$scratch/resources"; then
    fail "the sign-in screens are not in the APK"
  fi
}

check_identity
check_debuggable
check_permissions
check_exported
check_profile
check_native_libraries
check_debug_tooling
check_samples
check_sign_in

((failed == 0)) || exit 1
echo "Release APK checks passed."
