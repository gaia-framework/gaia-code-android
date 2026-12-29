#!/usr/bin/env bash
# Local smoke test. Uses a disposable key and never uploads the APK.
set -euo pipefail
umask 077

apk=${1:-app/build/outputs/apk/release/app-release-unsigned.apk}
version=$(sed -n 's/^gaiaVersionName=//p' gradle.properties | tr -d '\r')
root=$(mktemp -d "${TMPDIR:-/tmp}/gaia-sign-test.XXXXXXXX")
trap 'rm -rf -- "$root"' EXIT
export RUNNER_TEMP="$root"
export ANDROID_KEY_ALIAS=disposable
ANDROID_STORE_PASSWORD=$(openssl rand -hex 24)
export ANDROID_STORE_PASSWORD ANDROID_KEY_PASSWORD="$ANDROID_STORE_PASSWORD"

keytool -genkeypair -keystore "$root/test.p12" -storepass:env ANDROID_STORE_PASSWORD \
  -keypass:env ANDROID_KEY_PASSWORD -storetype PKCS12 -alias "$ANDROID_KEY_ALIAS" \
  -keyalg RSA -keysize 2048 -validity 2 -dname "CN=GAIA Code disposable test"
keytool -exportcert -alias "$ANDROID_KEY_ALIAS" -keystore "$root/test.p12" \
  -storepass:env ANDROID_STORE_PASSWORD -file "$root/cert.der"
ANDROID_SIGNING_CERT_SHA256=$(sha256sum "$root/cert.der" | cut -d' ' -f1)
ANDROID_KEYSTORE_BASE64=$(base64 < "$root/test.p12")
export ANDROID_SIGNING_CERT_SHA256 ANDROID_KEYSTORE_BASE64

sign() {
  bash .github/scripts/sign-apk.sh "$@"
}

sign "$version" "$apk" "$root/verified"
signed="$root/verified/gaia-code-android-$version.apk"
test -s "$signed"

if ANDROID_SIGNING_CERT_SHA256=$(printf '%064d' 0) sign "$version" "$apk" "$root/untrusted"; then
  echo "Accepted an untrusted signing identity" >&2
  exit 1
fi
if sign "$version" "$signed" "$root/resigned"; then
  echo "Accepted an already signed input" >&2
  exit 1
fi
if sign "0.0.0" "$apk" "$root/wrong-version"; then
  echo "Accepted the wrong version" >&2
  exit 1
fi
test ! -e "$root/untrusted"
test ! -e "$root/resigned"
test ! -e "$root/wrong-version"
echo "Verified APK identity, alignment, signature, certificate pin and negative cases"
