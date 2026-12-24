# GAIA Code for Android

[Architecture and contributor guide](ARCHITECTURE.md)

GAIA Code is an independently installable Compose client for the local Code pilot.
The package is `com.gaiaframework.code.android`. It uses a Code-only pairing and
shares the Kotlin session SDK with the Android Assistant.

## Architecture

The app uses Jetpack Compose and MVVM. `MainActivity` constructs the two
view models and injects the connection factory and encrypted preference
store. `CodeApp` collects their state with the activity lifecycle and routes
an authorized Android handoff. The Android Assistant and this app can be
built and installed independently.

| Module | Responsibility |
| --- | --- |
| `:app` | Activity entry points, signature checks, lifecycle binding and integration tests |
| `:core:model` | JVM types for files, paging, terminal leases and paired grants alongside the versioned Kotlin SDK |
| `:core:domain` | JVM interfaces for workspace operations, connection creation and device storage |
| `:core:data` | OkHttp transport, file decoding, SDK adapter, Android Keystore and navigation preferences |
| `:core:designsystem` | Theme, toolbar buttons, captions and confirmation dialogs |
| `:feature:auth` | Pairing form, server selection, opt-in and safe resume selection |
| `:feature:session` | Workbench state, snapshot reconciliation, access checks and action handlers |
| `:feature:tasks` | Session navigation, projects, linked tasks, task creation, history, follow-ups, side questions, routines and CI |
| `:feature:review` | Diff rendering, hunk controls, approval and interrupted checkout recovery |
| `:feature:editor` | Paged repository search, file editor and remote terminal |
| `:feature:workbench` | Adaptive navigation, tabs, foreground polling and unsaved-change dialogs |

`PairingViewModel` retains the server and opt-in selection. The one-time
code stays in the screen and clears on pause. A saved selection can resume
only on the same server, after a fresh authorization check. An incoming
handoff takes precedence over that selection.

`WorkbenchViewModel` exposes a read-only `StateFlow<WorkbenchState>`.
Its pairing, navigation, linked task, task, review and editor handlers share one
session store and the view model's coroutine scope. The store accepts one
operation at a time. A paired rerun submits two independent checks within
one operation. Search cancels superseded reads. Polling observes server
state without resubmitting commands. The snapshot reducer rejects stale or
unrelated revisions and keeps unsaved text attached to its original revision.
The feature modules depend on the domain contracts through the session
module. Only the app assembles the concrete HTTP and storage adapters.

## Run locally

Use JDK 17 or later with the Android SDK for API 37. Build the sibling Android
Assistant’s local Maven artifact before building this app. For a different local
repository location, supply `-PpilotRepo=<path>`.

```powershell
Push-Location ../android
.\gradlew.bat :sdk:code:publishPilotPublicationToPilotRepository
Pop-Location
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
.\gradlew.bat testDebugUnitTest :core:model:test :core:domain:test
.\gradlew.bat checkKotlinSources ktlintCheck lintDebug
```

The version catalog is in `gradle/libs.versions.toml`. Run
`checkKotlinSources` for all production, test and instrumentation Kotlin
sources, including Android modules using built-in Kotlin. The separate
`ktlintCheck` task checks Gradle scripts and JVM source sets.
`formatKotlinSources` applies source formatting locally.

Install the debug APK on the intended device. In the Assistant, open **More →
Code preview → Pair GAIA Code** to request a one-time code. Use your trusted
server URL and enter the code in the standalone app. The release configuration
requires HTTPS. For the disposable emulator only, the debug build also accepts
`http://127.0.0.1` with a local port forwarded through `adb reverse`.

By default only the server address and last selected session ID are saved.
**Stay connected until this pairing expires** is optional. It keeps a
Code-only grant encrypted with an Android Keystore key and bound to the exact
server address. A restart checks the grant, current permissions, and visible
sessions before reopening the selected session. A temporary server outage
offers **Retry saved connection** or **Forget saved connection** without
displaying previous work. Expiry, revocation and disconnect forget the grant.
Explicit disconnect also requests server revocation and forgets the selection.
Pair with a new code to resume after expiry.

The app does not persist editor drafts, pending decisions, pairing codes,
or terminal transcripts. It never replays commands when reconnecting.
Server work continues independently while the app is closed.

While the app stays open, an unconfirmed new task keeps its instructions,
target and model through refresh and activity recreation. **Retry** sends
the original request ID so the server can return a previously accepted task.
Changing the instructions, target or model creates a separate request.
An unchanged follow-up also reuses its request ID on the same task version.
After process death, inspect the session list before starting another task.
Drafts and retry IDs only live in memory. The foreground app checks for
revocation even on the task list or after an error. A denied pairing clears
the workspace and the saved grant.

## Open a session from the Assistant

The Assistant's **Open in GAIA Code** button requires the same signing
certificate on both Android applications. Provision matching release signing
identities before enabling this feature in a distribution channel. The debug
APKs can use a shared local debug certificate. A different signature leaves
the independent apps and manual pairing available.

The dedicated receiver checks the platform signature permission and caller.
Only a session ID and server digest cross the app boundary. A pending handoff
expires after three minutes in memory. The launcher ignores incoming intent
extras. GAIA Code never accepts a server override, session token, approval
or command through this route. It uses the server you selected, a separate
pairing, and a fresh authorized task list and snapshot. Finish pending drafts
or a terminal session before switching tasks from the Assistant.

For an isolated two-APK test, install the Assistant feature test APK, Code
debug APK and Code test APK on an empty disposable **GaiaCodePhone** device
at the specified emulator port. These scripts use synthetic loopback peers
and temporary test grants. The handoff test resets the display overrides.

```powershell
node scripts/pairing.cjs emulator-5582 scripts/isolated-grants.mjs
node scripts/handoff.cjs emulator-5582
node scripts/large-files.cjs emulator-5582
```

## Linked tasks

On a host with projects and review access, open **Linked tasks** from the
toolbar. Finish any open draft or terminal session first. Select a project
or all active tasks and choose two different tasks. Archived versions are
excluded. Review cards stack on phones and sit side by side in wider windows.
Expand a summary, changed files or saved check output to inspect either task.

**Rerun checks** acts on one task. **Rerun both checks** submits two
independent requests. If one response goes missing, **Retry request** reuses
its original request ID. Refresh to see current status. No action runs on
reconnect. On hosts that support saved pairs, running both checks saves
the pair in your account. **Open last check pair** reloads both reviews.
**Resume pending checks** reuses saved IDs only for unchanged, eligible
reviews. **Forget pair** removes that recovery record and leaves both tasks
intact. On older hosts, keep the comparison open until retries are resolved.

Choose **Prepare handoff here** in the destination card. The instructions
start empty. Optionally insert the other task’s latest review summary,
edit it, check the destination and model, then select **Send handoff**.
Only the approved instructions and model go into that turn. It can edit
files and run checks. Pending handoff retries and unsent text stay in
memory. A changed local checkout, queued instructions, an interrupted task
or a routine run can block the handoff. Review the task before continuing.

Run `LinkedTasksTest` with the app unit tests. `LinkedTasksUiTest` uses
synthetic worktrees and a simulated transport for phone and tablet testing.

## Approved routines and GitHub checks

When the server advertises `routines`, choose **Routines** in the task list.
Review the exact instructions, target, branch, host and model before **Run
once**. A checks-only routine runs the configured checks without a model.
An existing schedule displays its next run and remaining count. Manage
schedules in the signed-in Assistant. Starting a task never publishes it.
If recent runs are available, select one to reopen it after a fresh access
check. The displayed check result is the one saved with that run. Unknown
results are never counted as passes. Personal inbox alerts remain in the
Assistant, which can hand an authorized task to this paired app.

If the server grants `ci` and review access, open a pushed task and select
**GitHub checks**. Results are bound to the last pushed SHA. A new local
commit can have a different SHA. Use **Refresh checks** to fetch status
again without rerunning a workflow.

## Interrupted tasks

With an authorized interactive target, a blocked task can offer **Inspect
retained files**. That request uses the interrupted base and task version,
loads a read-only snapshot, and opens **Changes**. Inspect the patch before
choosing **Recover checkout** at the end of the changes. Confirming verifies
the exact review revision. An incomplete patch cannot be approved. Recovery
does not resume a model turn or run checks. Run checks separately.

## Workspace

The project list shows pinned tasks first, then project groups and unassigned
tasks. Filters survive opening a task and returning to the list. If the
server advertises `turnModels` and more than one model, select a model above
the follow-up field to change it. An unchanged choice omits the override.
The task and individual turns show the model reported by the server.

When the server advertises `worktreeStatus`, local reviews verify the
checkout on open, refresh and foreground polling. If files have changed,
use **Changes → Branch → Rerun checks** to obtain a new review. Saving,
staging and committing are blocked while the review is stale or the agent
cannot verify it.

- Open a recent or pinned session, search projects or start a task on an
  authorized target. When multiple models are enabled, choose one before
  starting the task. Tablets show sessions and task content together.
  For servers with archiving, open a finished session’s menu and choose
  **Archive session**. Select **Archived** to find and restore it. If the
  session changes elsewhere, it automatically returns to the active list.
- **Task** shows the conversation, checks and checkpoints. **Side chat** asks
  a separate, read-only question when the server permits it. Preview the
  changes a checkpoint restore would make before confirming it. A blocked
  checkout may also offer a recovery check.
- **Changes** loads Git scopes, folds files and shows old and new line numbers.
  Files with only additions or only deletions use one line-number column.
  Open **Unstaged** to stage a file or **Staged** to unstage it. When the
  server grants hunk actions, complete modified text files also offer
  **Stage hunk** and **Unstage hunk** beside each change. Each request binds
  the file and line range to both compared trees and the task revision.
  After a conflict, refresh and recheck the range before trying again.
  To commit, stage all changes or leave everything unstaged. Review the
  full change on **Branch**. Commit and push require separate decisions.
- **Files** searches paths across the whole repository, ignoring case. Each
  page shows at most 250 files. Use the previous and next arrows or type
  part of a path. Searching cancels superseded reads and preserves any
  editor draft. If the checkout changes, **Reload files** starts at the
  first page and keeps the search text. Older servers that return all paths
  use in-memory filtering and paging off the UI thread. Save uses both
  the original file digest and expected task version. Ctrl+S is supported.
  A conflicting save leaves the draft available to copy before reopening.
- **Terminal** runs remotely. A target with shell access supports a short-lived
  scratch copy, interrupt, reconnect and close. This does not change the retained
  checkout. Commands are never retried automatically.
- Targets marked as local by the server support editing, review, staging,
  configured checks, recovery and commits when authorized. They do not offer
  an arbitrary command prompt, interactive shell, checkpoint restore or push.

The server determines the available actions. This preview does not provide
local phone execution, a language server, debugger, PR creation, selective
restore, notifications or an Android release pipeline.

## Device checks

Use a dedicated emulator with an AVD name beginning with `GaiaCode`. Install both
APKs. The offline Compose checks use synthetic diffs and synthetic targets.

```powershell
adb -s emulator-5582 shell am instrument -w -e class com.gaiaframework.code.android.ReviewUiTest com.gaiaframework.code.android.test/androidx.test.runner.AndroidJUnitRunner
```

The following host scripts exercise the remote client. These optional tests need a new private lab session for the example
repository with a reviewed `docs/testing.md` change. Keep the local JSON file
outside the repository. It contains the loopback pilot endpoint, a disposable
Code-scoped token and that session ID.

```powershell
node scripts/lab.cjs emulator-5582 ../android-lab.json read
node scripts/lab.cjs emulator-5582 ../android-lab.json resize
node scripts/lab.cjs emulator-5582 ../android-lab.json exercise
```

For an authorized Local Agent session, `node scripts/lab.cjs emulator-5582
../local-qa.json local` verifies the picker, checks, review and a changed file
with read-only requests. It verifies checkout freshness when supported,
retains an unsent model choice across refresh and Activity recreation, and
tests an editor draft through phone and tablet resizing. It never submits a task.

The host keeps the credential. A temporary loopback relay restricts routes
and filters the session list. The pairing exchange is simulated. Read mode
checks the scope selector, file viewer and Activity recreation. Resize mode
keeps an unsaved editor draft through a phone-to-tablet transition and back,
then checks that a new task draft retains its target across recreation. It
only reads the remote API. The device size and density reset on exit. Exercise mode
also saves and restores an edit, stages and unstages it, changes project
membership and pins, then opens and closes a shell. Exercise mode changes
the test session’s history even after the file is restored. If interrupted,
inspect the disposable session before repeating. No publication route is
permitted. Screenshots contain test repository content and stay on the
emulator unless explicitly copied out.

The optional `lifecycle` mode creates one paid Luna task and asks one side
question on the same checkout. Use only with explicit approval for model
usage and a disposable emulator. It backgrounds the app, stops its process,
changes the emulator to tablet dimensions, then checks that reconnecting
loads the same session. It resets size and density afterwards. Inspect
the server task before attempting a rerun if a check times out.

### Local pairing check

With a dedicated disposable `GaiaCodePhone` emulator and a trusted local QA
adapter exporting `call(path, body, token)`, run the following from this
directory. The adapter must authenticate the QA account locally and call
the pilot server on loopback.

```powershell
node scripts/pairing.cjs emulator-5582 ../qa-api.mjs
```

The relay exchanges a one-time code for a real Code grant. The UI enters a
nonce instead of exposing the code to adb. The test restarts the app, injects
a temporary outage, revokes the first grant on the server, accelerates the
second grant's client-side deadline, pairs again without persistence, and
signs out. The relay excludes project data and disallows session mutations.

### Recover a real checks-only task

Use a disposable `GaiaCodePhone` emulator with a fresh debug app and its
instrumentation APK. The local QA adapter must export `call` and `paired`,
use a synthetic account and resolve only the local pilot backend. It must
offer an approved checks-only routine on Managed Docker.

```powershell
node scripts/routine-recovery.cjs emulator-5582 ../qa-api.mjs --run-checks
```

This starts **one real task**. Its review and notification remain with the
QA account. No LLM is requested. A host relay limits the device to that
one checks request and reads of its new session. The test backgrounds the
app, stops its process, waits for saved checks, and injects one temporary
HTTP 503 on reconnect. Retry must recover the original review even after
activity recreation, with exactly one task submission. The relay removes
its reverse and revokes its own grant. If a run is interrupted after
acceptance, inspect that task before starting another.

### Read-only routine review on a test handset

`ReviewUiTest#authorizedRoutineReview` is an opt-in check for a separately
built debug app with `applicationIdSuffix = ".qa.pilot89"`. Use only a
disposable account with an approved maintenance routine and a recent
review containing changes and passed checks. The host chooses an unused
high port and uses a device-specific `adb reverse --no-rebind` to the local
backend. It writes a new short-lived Code grant through standard input to
the QA app's private `cache/pilot-grant` using `run-as`. Never use a token as
a command-line or instrumentation argument. Supply only `qaReviewPort`.

The test removes the grant file before connecting. It opens Routines,
selects the recent session, validates its saved review and opens Changes.
Its network transport rejects every write. Revoke the grant on the host
even if the test fails, confirm it no longer works, remove only the reverse
created for the test, and uninstall the two isolated QA packages.
