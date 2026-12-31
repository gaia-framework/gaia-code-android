# GAIA Code for Android

[![CI](https://github.com/gaia-framework/gaia-code-android/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/gaia-framework/gaia-code-android/actions/workflows/ci.yml) [![SonarQube Cloud Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=gaia-framework_gaia-code-android&metric=alert_status)](https://sonarcloud.io/dashboard?id=gaia-framework_gaia-code-android)

Work on a repository from an Android phone or tablet. Start a task, steer a running agent, review its patch and run checks against the reviewed revision. The GAIA server and its workspace host execute the work. The Android app gives you the conversation, editor, terminal and review controls.

GAIA Code installs separately from [GAIA Assistant for Android](https://github.com/gaia-framework/gaia-android). You need Android 8.0 or later, a trusted [GAIA server](https://github.com/gaia-framework/gaia-framework) with Code enabled, and access to at least one repository.

When a [GitHub release](https://github.com/gaia-framework/gaia-code-android/releases) includes an APK, [verify the download](docs/release.md#verify-a-download) before installing it. You can also build the app locally.

## Build

Install JDK 21, the Android SDK platform 37.0 and Build Tools 37.0.0. Set `JAVA_HOME` and `ANDROID_HOME`. From the root of this checkout, fetch the Kotlin SDK revision used by CI and build a debug APK.

```sh
git clone https://github.com/gaia-framework/gaia-android.git ../gaia-android
git -C ../gaia-android checkout --detach "$(cat gradle/code-sdk-revision.txt)"
bash gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Already have a checkout or using Windows? See the [build guide](docs/development.md) for PowerShell, Android Studio, SDK overrides and tests.

## Start a task

1. In the Android Assistant, open **More → Code → Pair**. In the web Assistant, use **Code → Devices → Pair GAIA Code**. Open GAIA Code, enter the same HTTPS server and the one-time code, then connect.
2. Choose **New task**, select the repository and model, and enter an instruction. For a first task, try “Read the project’s build instructions and summarize the checks I should run.”
3. Open **Worked for** to inspect commands and edits. Review **Changes** and run checks before approving a commit. Server permissions determine which actions are available.

A phone shows one workspace tab at a time. On a tablet, keep the task beside its files or browser. To use tabs from a paired desktop, follow [Chrome setup](docs/shared-browser.md#share-tabs-that-are-already-open-in-desktop-chrome). The extension runs on the desktop.

## Guides

| Goal | Guide |
| --- | --- |
| Pair, reconnect or open a task from the Assistant | [Connection and recovery](docs/connection.md) |
| Steer work, delegate, attach media, answer questions or call | [Conversations](docs/conversations.md) |
| Review diffs, edit files, preview documents or debug | [Workspace](docs/workspace.md) |
| Name a task branch, push a commit or open a pull request | [GitHub publication](docs/workspace.md#task-branches-and-github) |
| Compare tasks, run routines and inspect GitHub checks | [Projects and automation](docs/projects.md) |
| Use a workspace preview, desktop Chrome or a Computer | [Browser](docs/shared-browser.md) |
| Change the app or SDK | [Architecture](docs/architecture.md) · [Development](docs/development.md) |
| Prepare a version | [Releases](docs/release.md) · [Changelog](CHANGELOG.md) |

## Contributing

Start with the [contribution guide](CONTRIBUTING.md) for setup, tests and pull requests.
[AGENTS.md](AGENTS.md) maps changes to the relevant architecture and testing guides.

[Code of conduct](CODE_OF_CONDUCT.md) · [Report a vulnerability privately](SECURITY.md) · [MIT license](LICENSE) · [Third-party components](THIRD_PARTY_NOTICES.md)
