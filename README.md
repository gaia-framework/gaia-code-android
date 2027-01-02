# GAIA Code for Android

[![CI](https://github.com/gaia-framework/gaia-code-android/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/gaia-framework/gaia-code-android/actions/workflows/ci.yml) [![SonarQube Cloud Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=gaia-framework_gaia-code-android&metric=alert_status)](https://sonarcloud.io/dashboard?id=gaia-framework_gaia-code-android)

Start a conversation on your phone, attach a repository when you're ready and review each change on your phone or tablet. Run checks in a managed container or on a computer paired with your GAIA server. You can edit files, use the terminal and follow a pull request from the same session.

| [Review a change on Android · 1 min 08 sec](docs/media/gaia-code-android.mp4) | [Import a GitHub repository · 20 sec](docs/media/gaia-code-catalog.mp4) |
| --- | --- |
| [![Review a calendar fix, then work across three repositories](docs/media/gaia-code-android-cover.jpg)](docs/media/gaia-code-android.mp4) | [![Import a private calendar repository into Managed Docker](docs/media/gaia-code-catalog-cover.jpg)](docs/media/gaia-code-catalog.mp4) |

The videos use sample repositories. The first follows a calendar fix from the starting branch to the checks and draft pull request, then switches from Managed Docker to a Local Agent. The second shows how to search GitHub and use an imported repository.

## Get started

GAIA Code installs separately from [GAIA Assistant for Android](https://github.com/gaia-framework/gaia-android). You need Android 8.0 or later and a trusted [GAIA server](https://github.com/gaia-framework/gaia-framework) with Code enabled. [Download the APK](https://github.com/gaia-framework/gaia-code-android/releases/latest) and [verify its signature and checksum](docs/release.md#verify-a-download), or [build locally](#build).

1. **Pair your device.** In the Android Assistant, open **More → Code → Pair**. In the web Assistant, use **Code → Devices → Pair GAIA Code**. Enter the same HTTPS server and the one-time code in GAIA Code. On a personal device you can [stay signed in](docs/connection.md#stay-signed-in-on-a-personal-device) by approving the matching number in Assistant.
2. **Choose where to start.** If you see **New session**, you can [start with a chat](docs/conversations.md#start-with-a-chat) and attach a repository later. If you see **New task**, select a repository first. On servers that allow it, choose [Import from GitHub](docs/conversations.md#import-a-github-repository) to add one.
3. **Check the workspace.** Choose the repository and host, review the [branches and permissions](docs/workspace.md#task-branches-and-github) and select a model. Try “Read the build instructions and summarize the checks I should run.”
4. **Review the result.** Open **Worked for** to inspect commands and edits. Use **Changes** to review the diff and run checks before deciding whether to publish. Available actions depend on your server permissions.

A phone shows one workspace tab at a time. On a tablet, keep the task beside its files or browser. To use tabs already open on a paired computer, [install the Chrome extension](docs/shared-browser.md#share-tabs-that-are-already-open-in-desktop-chrome) or [load a local build](docs/shared-browser.md#build-the-extension-locally) on that computer.

## Build

Install JDK 21, the Android SDK platform 37.0 and Build Tools 37.0.0. Set `JAVA_HOME` and `ANDROID_HOME`. Use the [matching Kotlin SDK](docs/development.md#resolve-the-kotlin-sdk). Skip the Git commands if the adjacent checkout is already on the pinned revision. Run from the root of this checkout.

```sh
git clone https://github.com/gaia-framework/gaia-android.git ../gaia-android
git -C ../gaia-android checkout --detach "$(cat gradle/code-sdk-revision.txt)"
bash gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Already have a checkout or using Windows? See the [build guide](docs/development.md) for PowerShell, Android Studio, SDK overrides and tests.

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
