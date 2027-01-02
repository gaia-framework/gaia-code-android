# Emulator scenarios

## Trusted sign-in without an account

Install both debug APKs on a dedicated, unpaired test emulator named
`GaiaCodePhone`, `GAIA_Code_Trust_26` or `GAIA_Code_Trust_37`. Use Node 24
and replace the serial below with the dedicated emulator’s serial.

```sh
node scripts/scenarios/trusted-device.ts emulator-5584
```

A local peer checks Android Keystore signatures, pending approval,
process restart, encrypted file drafts and unsent follow-up text. It
verifies that offline sign-out clears local drafts and keys before the
app can deliver the removal receipt on a later launch. It does not contact a GAIA account or server.

## Test environment

Use Node.js 24.16 or later in the 24.x line. Run commands from the repository root.

## What runs where

The [TypeScript drivers](../scripts/scenarios) run on the developer's computer.
Node loads the files directly, strips the types and uses built-in modules to
start loopback HTTP fixtures, coordinate `adb` and check requests across app
restarts. For example, the pairing driver simulates an outage and revokes a
synthetic grant between test runs.

The [Kotlin instrumentation tests](../app/src/androidTest) run on the emulator
in a separate test APK. They interact with the Android UI and inspect the
device's state. The app APK contains neither the test drivers nor the
instrumentation tests. Installing and using GAIA Code requires no Node.js.

Run the script checks below alongside [Android lint and the Kotlin
tests](development.md#build-and-test). The automatic SonarCloud analysis for
this Gradle project indexes `src/main` and `src/test`. Its result does not
cover `scripts` or `app/src/androidTest`.

## Check the scripts without a device

```sh
node --test "scripts/test/*.test.ts"
```

The [tests](../scripts/test) use mock devices, synthetic credentials and HTTP on the host loopback interface. They never start an emulator. To type-check separately, point `NODE_MODULES` at an existing directory containing TypeScript 5.9 and `@types/node` 24, such as a GAIA Framework development checkout.

```sh
node "$NODE_MODULES/typescript/bin/tsc" -p scripts/tsconfig.json --typeRoots "$NODE_MODULES/@types"
```

## Use an emulator

Set `ANDROID_HOME` to the absolute path of the Android SDK with Platform
Tools installed. The drivers use `platform-tools/adb` (`adb.exe` on Windows)
from that SDK. They also accept `ANDROID_SDK_ROOT` if `ANDROID_HOME` is unset.

Build both [debug APKs](development.md#build-and-test) and install the app and test APKs on a disposable AVD named `GaiaCodePhone`. Set `SERIAL` to its identifier from `adb devices`, such as `emulator-5554`. Start each scenario with fresh app data and no existing pairing. Leave rotation unlocked and remove display overrides before the handoff test.

```sh
node scripts/scenarios/pairing.ts "$SERIAL" scripts/fixtures/isolated-grants.ts
node scripts/scenarios/large-files.ts "$SERIAL"
node scripts/scenarios/handoff.ts "$SERIAL"
```

- [Pairing](../scripts/scenarios/pairing.ts) verifies saved connections, service interruption, restart, revocation, expiry and logout. The [in-memory adapter](../scripts/fixtures/isolated-grants.ts) needs no server. For an isolated server that only permits review, append `--review-only` to check that the restored client can review and cannot take interactive actions.
- [File navigation](../scripts/scenarios/large-files.ts) serves 100,000 synthetic paths and checks paging, search, opening a file and recovery from a stale cursor.
- [Assistant handoff](../scripts/scenarios/handoff.ts) also requires the Android Assistant feature's `CodeHandoffTest` instrumentation APK and companion target, signed with the same debug key. It rotates and resizes the display and checks that another account cannot read task details.

The [loopback relay](../scripts/lib/peer.ts) reserves an adb reverse port without replacing existing mappings. The scripts remove their own mappings. Stop the dedicated emulator from Android Studio's Device Manager when finished.

## Managed workflows

Use an isolated backend and a dedicated test account with access only to the intended disposable target. Keep configuration, task IDs and adapter code outside the checkout. Never pass an access token on the command line.

| Driver | Inputs and effects |
| --- | --- |
| [Lab](../scripts/scenarios/lab.ts) | `node scripts/scenarios/lab.ts "$SERIAL" "$CONFIG" read` accepts a disposable AVD whose name begins with `GaiaCode`. The private JSON file contains `endpoint` set to `http://127.0.0.1:24562/api/v1`, `token` and `sessionId` for a task in review. The token stays on the host. |
| [Routine recovery](../scripts/scenarios/routine-recovery.ts) | `node scripts/scenarios/routine-recovery.ts "$SERIAL" "$ADAPTER" --run-checks` starts one checks-only Managed Docker routine. It tests recovery after a restart and a temporary outage and confirms that the host grant is revoked. |
| [Project handoff](../scripts/scenarios/project-handoff.ts) | `node scripts/scenarios/project-handoff.ts "$ADAPTER" "$TASK_FILE"` requires `QA_TARGET` set to the dedicated device serial and `QA_PROJECT_PORT=24982`. Use only with a separately prepared `com.gaiaframework.code.android.qa.pilot89` debug package and matching test APK. The task file holds one disposable session UUID for an unassigned, one-file review. The script creates and removes a temporary project, passes a device grant over stdin into the private app cache, revokes it and verifies restoration. |

The lab defaults to `read`. Use `resize` to check display changes or `local` for a Local Agent review. Other modes require the `lab` target. `exercise` edits and restores `docs/testing.md`, stages and unstages that file and tests projects and a terminal. `lifecycle` starts a new model task and asks one side question. These modes may run commands or incur provider charges.

Use only a trusted, local [adapter](../scripts/lib/contracts.ts) module. It runs on the host and exports `call(path, body?, bearer?)` for the isolated Code API. For recovery and project handoff it must also export `paired()`, returning a fresh test grant. Failed calls must reject with an HTTP `status` so cleanup can distinguish revoked grants from outages.
