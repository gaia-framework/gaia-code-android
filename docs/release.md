# Releases

The app has its own version history. It follows the [Android Assistant release pattern](https://github.com/gaia-framework/gaia-android/blob/develop/docs/release.md) and uses the organization's release synchronization workflow. CI builds an unsigned APK to check the package and version. Stable GitHub releases contain source and can include an opt-in signed APK. Play distribution and Kotlin SDK publication remain separate.

## Prepare a branch

1. Branch from `develop` as `release/X.Y.Z`, or from `main` as `hotfix/X.Y.Z`. Use a version higher than the last release.
2. Set `gaiaVersionName=X.Y.Z` in [gradle.properties](../gradle.properties). Add a matching `## vX.Y.Z` heading and release notes in the [changelog](../CHANGELOG.md).
3. Confirm the [Kotlin SDK revision](../gradle/code-sdk-revision.txt) builds from a fresh checkout. Run the [development checks](development.md#build-and-test).
4. Push the branch. [CI](../.github/workflows/ci.yml) lints sources, runs JVM tests and assembles the APKs. [Release](../.github/workflows/release.yml) checks the branch version. A candidate push creates no release or tag.
5. Open a pull request into `main` and use **Create a merge commit**. The reviewed branch head must be the second parent. Squashing and rebasing discard that relationship.

## Version checks

[GitVersion](../GitVersion.yml) uses GitFlow, with `alpha` on develop and `beta` on release and hotfix branches. The workflow runs the [version script](../.github/scripts/release-version.sh) with full history in a disposable checkout. It checks the exact commit SHA, branch name, calculated version and Gradle version. Avoid running this script in a working checkout because it moves local branch references.

The Android package name is `com.gaiaframework.code.android`. Gradle uses the base version as the APK's `versionName` and computes `versionCode` as `major × 1,000,000 + minor × 1,000 + patch`. Each component is 0–999 and the result must be positive. For example, `0.1.0` maps to `1000`. A candidate's beta suffix describes the Git revision. Release APK verification uses the stable base version.

## Enable signed downloads

Only maintainers of the upstream repository can enable release signing. Feature branches, pull request CI and release candidates never use release signing credentials.

1. Create a GitHub **android-release** environment. Limit deployments to the protected `main` branch, require a trusted reviewer and prevent self-review. Review every change to the workflow and release scripts before approving a deployment.
2. Select the existing Android app signing key, or create one once for the first binary release and back it up securely. Android updates require a compatible signing identity. For [Assistant handoff](connection.md), use a shared signer or coordinate the separate Code release certificate pin in the Assistant. Verify the installed app signature before updating that pin. A Play upload certificate can differ from the installed app’s certificate.
3. Store the keystore as one base64 line in the environment secret `ANDROID_KEYSTORE_BASE64`. Set `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` and `ANDROID_STORE_PASSWORD` as environment secrets. Keep these values out of repository files, logs and command-line arguments.
4. Read the certificate’s SHA-256 fingerprint independently using `keytool -list -v` on the trusted keystore. Save the 64 hexadecimal digits, optionally colon-separated, in the environment variable `ANDROID_SIGNING_CERT_SHA256`. Publish the trusted fingerprint separately so users can compare their download.
5. Set the **repository variable** `ANDROID_SIGN_RELEASES` to `true` last. Unset or `false` keeps releases source-only. Other values stop the workflow.

The build hands off its APK by immutable artifact ID and SHA-256 digest. A separate read-only runner verifies the digest and package, aligns the APK, signs it, checks alignment and verifies the signature and pinned signer. The publishing job receives the verified APK and digest without the keystore. Missing credentials, an invalid certificate or a failed signing job block publication when signing is enabled. Intermediate artifacts expire after one day. Rerun the entire workflow if they expire.

To rehearse without release credentials, build the unsigned release APK and run `bash .github/scripts/test-sign-apk.sh` with Android Build Tools 37.0.0, JDK 21 and OpenSSL on Linux. It generates a disposable key, checks signing and rejects wrong certificates, already signed inputs and version mismatches. No files are uploaded.

## Verify a download

Download the APK and matching checksum from the same release. Replace the sample version with the release version and run these commands in the download directory.

```sh
version=0.1.0
sha256sum --check "gaia-code-android-$version.apk.sha256"
"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --verbose --print-certs "gaia-code-android-$version.apk"
```

Check that the signer’s SHA-256 fingerprint matches the maintainer’s trusted value. The companion checksum alone verifies file integrity. Install only after verifying both.

## Publication and synchronization

Only a merged release or hotfix from the same upstream repository can trigger stable publication. GitVersion must calculate the exact stable version on the merge commit. The build checks the unsigned APK with `aapt2`. The publishing job then tags that commit with `vX.Y.Z` and creates the GitHub Release from its changelog section. A conflicting tag stops publication. A retry checks any release already at that tag. For a signed release both existing files must match byte for byte. The workflow never replaces a published binary.

The final job calls the [shared release sync](https://github.com/gaia-framework/.github/blob/857a29848d566ed737126f5d39b10b83fc7e8132/.github/workflows/sync-release.yml) with `main` as the source and `develop` as the target. This works even when `develop` is the repository default. It can open or reuse a synchronization pull request and request automatic merging where repository policy permits. Review any conflicts through the normal pull request process. Rerun only the failed jobs after resolving access or service problems.

The workflow uses the repository token. GitHub Actions must be allowed to create pull requests for synchronization. The release job needs contents write access, and synchronization also needs pull requests write access. Pull request CI has read access only.
