# Releases

The app has its own version history. It follows the [Android Assistant release pattern](https://github.com/gaia-framework/gaia-android/blob/develop/docs/release.md) and uses the organization's release synchronization workflow. A GitHub Release contains source. CI builds an unsigned APK to check the package and version. Signing, Play distribution and publishing the Kotlin SDK are separate operations.

## Prepare a branch

1. Branch from `develop` as `release/X.Y.Z`, or from `main` as `hotfix/X.Y.Z`. Use a version higher than the last release.
2. Set `gaiaVersionName=X.Y.Z` in [gradle.properties](../gradle.properties). Add a matching `## vX.Y.Z` heading and release notes in the [changelog](../CHANGELOG.md).
3. Confirm the [Kotlin SDK revision](../gradle/code-sdk-revision.txt) builds from a fresh checkout. Run the [development checks](development.md#build-and-test).
4. Push the branch. [CI](../.github/workflows/ci.yml) lints sources, runs JVM tests and assembles the APKs. [Release](../.github/workflows/release.yml) checks the branch version. A candidate push creates no release or tag.
5. Open a pull request into `main` and use **Create a merge commit**. The reviewed branch head must be the second parent. Squashing and rebasing discard that relationship.

## Version checks

[GitVersion](../GitVersion.yml) uses GitFlow, with `alpha` on develop and `beta` on release and hotfix branches. The workflow runs the [version script](../.github/scripts/release-version.sh) with full history in a disposable checkout. It checks the exact commit SHA, branch name, calculated version and Gradle version. Avoid running this script in a working checkout because it moves local branch references.

The Android package name is `com.gaiaframework.code.android`. Gradle uses the base version as the APK's `versionName` and computes `versionCode` as `major × 1,000,000 + minor × 1,000 + patch`. Each component is 0–999 and the result must be positive. For example, `0.1.0` maps to `1000`. A candidate's beta suffix describes the Git revision. Release APK verification uses the stable base version.

## Publication and synchronization

Only a merged release or hotfix from the same upstream repository can trigger stable publication. GitVersion must calculate the exact stable version on the merge commit. The build checks the unsigned APK with `aapt2`. The publishing job then tags that commit with `vX.Y.Z` and creates the GitHub Release from its changelog section. A conflicting tag stops publication. An existing release at the expected tag is reused.

The final job calls the [shared release sync](https://github.com/gaia-framework/.github/blob/857a29848d566ed737126f5d39b10b83fc7e8132/.github/workflows/sync-release.yml) with `main` as the source and `develop` as the target. This works even when `develop` is the repository default. It can open or reuse a synchronization pull request and request automatic merging where repository policy permits. Review any conflicts through the normal pull request process. Rerun only the failed jobs after resolving access or service problems.

The workflow uses the repository token. GitHub Actions must be allowed to create pull requests for synchronization. The release job needs contents write access, and synchronization also needs pull requests write access. Pull request CI has read access only.
