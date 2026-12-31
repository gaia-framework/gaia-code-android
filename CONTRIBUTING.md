# Contributing to GAIA Code for Android

Thanks for helping improve the Android client. Please follow the
[Code of Conduct](CODE_OF_CONDUCT.md). Contributions use the
[MIT license](LICENSE). For sensitive reports, follow [Security](SECURITY.md)
and keep credentials, private repositories and task content out of public issues.

## Start a change

1. Branch from the upstream `develop` branch. If your fork only has its
   default branch, add the upstream remote and fetch `develop` first.
   A branch named `feature/short-description` runs [Android CI](.github/workflows/ci.yml)
   on push when Actions is enabled.
2. Follow [Development](docs/development.md) for JDK 21, Android Platform 37.0,
   Build Tools 37.0.0, the Gradle wrapper and the pinned Kotlin SDK. CI reads
   that SDK from the public Android Assistant repository. You can build and
   run local tests without pairing, signing credentials or a live server.
3. Use the [architecture guide](docs/architecture.md) to find the owning
   module. Group new code and its tests with the existing feature. Keep
   transport and persistence behind domain interfaces. Document user-visible
   changes in the relevant [guide](README.md#guides).

For example, in a fresh clone of your fork with only the `origin` remote,
use the following commands to start a pairing fix.

```sh
git remote add upstream https://github.com/gaia-framework/gaia-code-android.git
git fetch upstream develop
git switch --no-track -c feature/pairing-fix upstream/develop
```

## Verify the change

Run these commands from the repository root with the SDK resolved. Use
`.\gradlew.bat` in place of `bash gradlew` in PowerShell. The scripts use
Node.js 24.16 or newer in the 24.x line.

```sh
node --test "scripts/test/*.test.ts"
bash gradlew checkKotlinSources ktlintCheck lintDebug
bash gradlew testDebugUnitTest :core:model:test :core:domain:test
bash gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease
```

Add a focused regression test for fixes. Keep reusable synthetic fixtures in
the test source set. For pairing, handoff or workspace changes, follow the
[emulator scenarios](docs/emulator-scenarios.md) on a dedicated test device.
Use a disposable account and repository for server checks. For changes to
Compose, check phone and tablet layouts, large text, rotation and return
from the background. Check [connection recovery](docs/connection.md) when
changing stored state, permissions or interrupted operations.

## Submit a pull request

GitHub opens `main` by default. For feature PRs, select
`develop` as the base before opening the PR. Maintainers cut
`release/*` from `develop` and target `main` for the release.

Describe what changes for the user, how to reproduce the
original problem and what you verified. Separate JVM and script test results,
APK builds, device runs with API levels and live server checks. Building a
test APK only verifies compilation. Include redacted screenshots for UI changes
when available and name any checks you could not run.

Leave `gaiaVersionName` and release tags to maintainers. The Kotlin SDK pin
changes independently of the Android app version. For release or hotfix work,
follow [Releases](docs/release.md), including the matching changelog heading,
version checks and merge strategy. Forks and ordinary pull requests run CI
without publishing a release.

## Fork CI access

When an upstream run needs approval, ask a maintainer to review the workflow.
Private repositories also require the organization and repository to allow fork
pull request workflows. If those runs are disabled, include the local test
results and tell the maintainer which checks still need to run. Keep fork
validation read-only and leave publishing credentials out of the build.
