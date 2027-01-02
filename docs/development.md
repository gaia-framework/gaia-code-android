# Development

Use the Gradle wrapper with JDK 21 and Android platform 37.0. The app targets API 37 and runs on API 26 and later. Install Android SDK Platform Tools and Build Tools 37.0.0. Set `ANDROID_HOME` to your SDK and `JAVA_HOME` to the JDK. Android Studio can use its SDK settings and a project Gradle JDK.

[Android CI](../.github/workflows/ci.yml) validates each push to `feature/**`. Pull requests run separately against the merge revision. Feature pushes cannot start a [release](../.github/workflows/release.yml).

## Resolve the Kotlin SDK

CI checks out [gaia-android](https://github.com/gaia-framework/gaia-android) at the [pinned commit](../gradle/code-sdk-revision.txt). Its standalone `sdk/code` Gradle build reads the parent `gradle/libs.versions.toml` catalog. You can develop both checkouts together without building the Assistant APK or publishing a package.

For a clean sibling build from local sources, use an existing GAIA Android checkout containing the pinned commit. These PowerShell commands leave the original source checkout untouched. Run them from GAIA Code with an unused destination directory.

```powershell
$source = "C:\path\to\local\gaia-android"
$revision = (Get-Content gradle/code-sdk-revision.txt).Trim()
git clone --no-checkout $source ../gaia-android
if ($LASTEXITCODE) { throw "Choose an unused SDK destination." }
git -C ../gaia-android checkout --detach $revision
if ($LASTEXITCODE) { throw "The local source must contain the pinned SDK commit." }
.\gradlew.bat :app:assembleDebug
```

If the source is already the sibling checkout, verify `git -C ../gaia-android rev-parse HEAD` against the pin. A separate clean clone can also be placed elsewhere and selected with `"-PpilotSdk=../sdk-validation/gaia-android/sdk/code"`. Publish the SDK revision before running remote CI or distributing the standalone build.

To build with the public revision, create a new sibling checkout in PowerShell.

```powershell
git clone https://github.com/gaia-framework/gaia-android.git ../gaia-android
git -C ../gaia-android checkout --detach (Get-Content gradle/code-sdk-revision.txt)
.\gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

For macOS or Linux, use the [shell commands in the README](../README.md#build). To use an existing Assistant checkout, choose one source.

| Source | Gradle selection |
| --- | --- |
| Adjacent checkout | Automatically resolves a single `../gaia-android/sdk/code` or `../android/sdk/code`. |
| Another directory or both adjacent checkouts present | Pass `-PpilotSdk=/path/to/gaia-android/sdk/code` or set `pilotSdk` in your user Gradle properties. |
| Local Maven package | In the Assistant repository run `:sdk:code:publishPilotPublicationToPilotRepository`. In Code pass `-PpilotRepo=/path/to/gaia-android/sdk/code/build/repository`. Republish when the SDK changes. |

The SDK's local Maven version is independent of the app version. To update the pin, push the reviewed SDK change to the public Android repository first. Update the full commit hash, then check the Code build against that source. Keep its version catalog alongside the SDK.

## Build and test

Open the repository root in Android Studio or run the wrapper from that directory. On Windows, substitute `.\gradlew.bat` for `bash gradlew`.

```sh
bash gradlew checkKotlinSources ktlintCheck lintDebug
bash gradlew testDebugUnitTest :core:model:test :core:domain:test
bash gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease
```

`checkKotlinSources` includes production, unit and instrumentation Kotlin files from modules using built-in Kotlin. `ktlintCheck` includes Gradle scripts and JVM source sets. `formatKotlinSources` rewrites Kotlin sources. Review the diff after running it.

The app and test APKs are separate outputs. A compiled test APK does not run device tests. With a dedicated emulator connected, run an instrumented suite such as the browser UI tests.

```sh
bash gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.gaiaframework.code.android.browser.SharedBrowserUiTest
```

When changing transport policy, run `EndpointTest` using the unit test command
above. On a disposable emulator, run the same device
test command with `com.gaiaframework.code.android.connection.NetworkPolicyTest`
to check Android's effective policy. Release builds require HTTPS even for
localhost. Debug builds allow HTTP only to `127.0.0.1` for the local relay.

See [Emulator scenarios](emulator-scenarios.md) for end-to-end pairing, handoff, file navigation and managed review flows.

Use a disposable account and a test workspace for changes that reach a server. Never commit pairing codes or signing material. See [Architecture](architecture.md) for ownership and lifecycle constraints, [Chrome setup](shared-browser.md) for build overrides and [Releases](release.md) for version checks.
