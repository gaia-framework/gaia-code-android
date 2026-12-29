#!/usr/bin/env bash
set -euo pipefail

version=${1:?Expected MAJOR.MINOR.PATCH}
part='(0|[1-9][0-9]{0,2})'
[[ "$version" =~ ^$part\.$part\.$part$ ]] || { echo "Invalid app version" >&2; exit 1; }
IFS=. read -r major minor patch <<< "$version"
code=$((major * 1000000 + minor * 1000 + patch))
apk=${2:-app/build/outputs/apk/release/app-release-unsigned.apk}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME}}
package=$("$sdk/build-tools/37.0.0/aapt2" dump badging "$apk" | grep '^package:')
expected="package: name='com.gaiaframework.code.android' versionCode='$code' versionName='$version'"
[[ "$package" == "$expected"* ]] || { echo "Unexpected APK identity or version: $package" >&2; exit 1; }
echo "$expected"
