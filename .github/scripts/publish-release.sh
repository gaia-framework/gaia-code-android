#!/usr/bin/env bash
# Publish the reviewed merge commit without moving tags or replacing existing binaries.
set -euo pipefail

[[ "$TAG" == "v$VERSION" && "$REVISION" =~ ^[0-9a-f]{40}$ ]]
assets=()
case "$SIGNED" in
  true)
    apk="$RUNNER_TEMP/assets/gaia-code-android-$VERSION.apk"
    assets=("$apk" "$apk.sha256")
    ;;
  false) ;;
  *) exit 1 ;;
esac

tagged_revision() {
  gh api "repos/$GITHUB_REPOSITORY/git/matching-refs/tags/$TAG" \
    --jq ".[] | select(.ref == \"refs/tags/$TAG\") | .object.sha"
}

tagged=$(tagged_revision)
if [[ -n "$tagged" && "$tagged" != "$REVISION" ]]; then
  echo "::error::$TAG already exists at $tagged, not $REVISION" >&2
  exit 1
fi

existing="$RUNNER_TEMP/existing-release.json"
if gh release view "$TAG" --json isDraft,isPrerelease > "$existing" 2>/dev/null; then
  if [[ -z "$tagged" ]] || ! jq -e '(.isDraft or .isPrerelease) | not' "$existing" >/dev/null; then
    echo "::error::Inspect the existing release and tag for $TAG before retrying." >&2
    exit 1
  fi
  for asset in "${assets[@]}"; do
    gh release download "$TAG" --pattern "${asset##*/}" --output "$RUNNER_TEMP/existing-${asset##*/}"
    cmp "$asset" "$RUNNER_TEMP/existing-${asset##*/}" || {
      echo "::error::Existing release asset differs. No files were replaced." >&2
      exit 1
    }
  done
  echo "$TAG already has a matching GitHub Release."
  exit 0
fi

if [[ -z "$tagged" ]]; then
  gh api "repos/$GITHUB_REPOSITORY/git/refs" --method POST -f ref="refs/tags/$TAG" -f sha="$REVISION" >/dev/null
fi
[[ "$(tagged_revision)" == "$REVISION" ]]
gh release create "$TAG" --verify-tag --title "GAIA Code for Android $TAG" \
  --notes-file "$RUNNER_TEMP/notes.md" "${assets[@]}"
