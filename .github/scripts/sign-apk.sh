#!/usr/bin/env bash
# Sign only the APK produced by the release build. No Gradle or SDK source runs here.
set -euo pipefail
umask 077

version=${1:?Expected MAJOR.MINOR.PATCH}
input=${2:?Expected unsigned APK}
destination=${3:?Expected output directory}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME}}
tools="$sdk/build-tools/37.0.0"
fingerprint=${ANDROID_SIGNING_CERT_SHA256:?Missing pinned certificate fingerprint}
fingerprint=${fingerprint//:/}
[[ "$fingerprint" =~ ^[0-9a-fA-F]{64}$ ]] || { echo "Invalid certificate fingerprint" >&2; exit 1; }
: "${ANDROID_KEY_ALIAS:?Missing signing alias}" "${ANDROID_KEYSTORE_BASE64:?Missing keystore}"
: "${ANDROID_STORE_PASSWORD:?Missing keystore password}" "${ANDROID_KEY_PASSWORD:?Missing key password}"

export -n ANDROID_KEYSTORE_BASE64 ANDROID_STORE_PASSWORD ANDROID_KEY_PASSWORD
work=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/gaia-sign.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
printf '%s' "$ANDROID_KEYSTORE_BASE64" | base64 --decode > "$work/release.keystore"
unset ANDROID_KEYSTORE_BASE64

bash .github/scripts/verify-apk.sh "$version" "$input"
if "$tools/apksigner" verify "$input" >/dev/null 2>&1; then
  echo "Expected an unsigned APK" >&2
  exit 1
fi

"$tools/zipalign" -P 16 4 "$input" "$work/aligned.apk"
export ANDROID_STORE_PASSWORD ANDROID_KEY_PASSWORD
"$tools/apksigner" sign --ks "$work/release.keystore" --ks-key-alias "$ANDROID_KEY_ALIAS" \
  --ks-pass env:ANDROID_STORE_PASSWORD --key-pass env:ANDROID_KEY_PASSWORD \
  --v4-signing-enabled false --out "$work/signed.apk" "$work/aligned.apk"
unset ANDROID_STORE_PASSWORD ANDROID_KEY_PASSWORD

"$tools/zipalign" -c -P 16 4 "$work/signed.apk"
"$tools/apksigner" verify --verbose --print-certs "$work/signed.apk" | tr -d '\r' > "$work/certs"
# Build Tools 37 prefixes a v3 certificate with "V3.0 Signer:".
grep -qx 'Number of signers: 1' "$work/certs"
actual=$(sed -nE 's/^(V[0-9.]+ Signer:|Signer #[0-9]+) certificate SHA-256 digest: ([0-9a-fA-F]{64})$/\2/p' "$work/certs")
if [[ "${actual,,}" != "${fingerprint,,}" ]]; then
  echo "Unexpected signer certificate or signer count" >&2
  exit 1
fi
bash .github/scripts/verify-apk.sh "$version" "$work/signed.apk"
mkdir -p "$destination"
cp "$work/signed.apk" "$destination/gaia-code-android-$version.apk"
