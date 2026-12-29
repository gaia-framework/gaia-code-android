#!/usr/bin/env bash
# Prints GitHub Release notes: the version's CHANGELOG.md section, followed by a note
# about the available installation options.
#
# Usage: release-notes.sh <X.Y.Z> <build-guide-url>
set -euo pipefail

version=${1:?Expected the release version}
build_guide=${2:?Expected the build guide URL}

notes=$(awk -v heading="## v$version" '
  index($0, heading) == 1 && (length($0) == length(heading) || substr($0, length(heading) + 1, 1) == " ") { found = 1; next }
  found && /^## / { exit }
  found { print }
' CHANGELOG.md)

if [[ -z "${notes//[[:space:]]/}" ]]; then
  echo "::error::CHANGELOG.md has no notes under '## v$version'" >&2
  exit 1
fi
printf '%s\n' "$notes" | sed -e '/./,$!d'
printf '\n### Installing\n\n'
if [[ "${SIGNED:-false}" == true ]]; then
  printf 'Download `gaia-code-android-%s.apk` and its matching `.sha256` file. Verify the checksum and signing certificate before installing.\n\n' "$version"
fi
printf 'Follow the [build guide](%s) to build and install the Android app from source.\n' "$build_guide"
