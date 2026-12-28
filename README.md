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

### Conversation and session organization

**Attach media.** On servers with multimodal models, tap **+** in Instructions
or the follow-up field for photos, audio or video. Paste a copied image from
the same menu or press Ctrl+V. Tap a thumbnail or filename to preview it.
Use the close icon to remove a draft item. Include a text instruction.
The model advertises which formats it accepts. If changing models makes an
attachment incompatible, switch back or remove the file to continue.
Attachments sent while the agent is working go into a queued follow-up.
After reconnecting, open the task to see the original files alongside the
prompt. Unsent files remain local to the current pairing.

**Delegate work.** When the server supports delegation, open **New task**
and choose **Delegation**. Leave it off to work with just the lead, choose
**Subagents** for independent assignments or **Agent team** for coordinated
work. The choice lasts for the task and also applies when starting by voice.
Open that same menu again to choose how agents work. **Shared workspace**
lets agents edit task files with revision and approval checks. **Separate
worktrees** keeps edits isolated until the lead reviews and imports them.
**Advice only** leaves editing to the lead. Shared files are selected by
default only on supported targets. Other targets default to advice only.
Local repositories require separate server support. Temporary server
worktrees for local tasks contain files read by the lead.

Ask the lead to delegate a specific assignment. Tap an agent name or open
**Agents** on the relevant turn to see the assignment, model, workspace
results and available transcript. **Earlier messages** loads older pages.
The refresh button returns to the latest messages. When available, the
context button shows that agent’s own last request.

Open **Settings** to check your account and server, choose a light, dark or
system theme and select a provider, model and voice for reading and calls
independently. A missing provider, model or voice requires a new selection.
Choices are stored on this device for the connected server and account.
If the server omits the account, choices last for the current pairing only.
Completed answers include copy, read aloud when available and an overflow
menu for the specific run. Stop reading from the answer or the top bar.

Tap the headphones in a task or in **New task** to review call access.
Before starting, check the repository, coding model, permissions and any
local worktree revision. Starting a call requests the microphone. The voice
provider receives audio and task context. GAIA saves transcripts and assistant
audio with the task. Say “Code task, …” to submit coding work, “Code status”
for progress and “Code answer, …” for clarification. Use the requested phrase
for eligible spoken approvals. Publishing still requires the visual flow.
Mute or end a call from the bar at the top. You can review files, changes and
other tabs within the same task without ending the call. You can change the
theme and reading voice in Settings during a call. To change the calling voice
or provider, end the current call first.
When a spoken request creates a task, its conversation opens during the call.
The original typed instructions stay in your draft. Existing calls
use the task’s saved permissions. A one-turn debugging choice belongs to a
typed request and cannot be granted to a call.

The active transcript appears while you talk. When you hang up, open
**Call history** to review it. A single transcript opens directly. When
there are several calls, choose a **Voice call** by its time and preview.
**Earlier messages** and **Later messages** page through long conversations.
A single long call can span multiple pages.
**Task status** is a receipt from the coding server, such as a queued
follow-up. **Voice assistant** identifies a spoken answer. When both say
the same thing they share one row with the original recording.

The speaker beneath a voice response plays the saved audio. Tap the same
control to stop, or use the stop icon in the toolbar if the recording has
scrolled out of view. Collapsing a transcript stops its recording. Reading
a written answer and live calls continue when you collapse saved calls.
**Copy** copies the original text. The pencil adds
text to your draft without submitting it. Unsent follow-ups survive switching
tasks while connected. Disconnecting or closing the app clears those drafts.

Leaving the task or backgrounding the app ends the call. Work already
accepted by the coding agent can continue on the server.

Tap **Working for** or **Worked for** to expand a turn’s progress updates.
The latest group of tools stays visible. Expand a group to see files, line
counts, commands and their status. Tap an edit to see its captured patch or
a command to see its captured output. Copy the patch, command or output separately.
In a verified interactive review, the open-file arrow goes to the current
checkout. It can differ from the changes recorded in the conversation.

Tap the model on a new task, follow-up, queued request or linked handoff.
Search the server’s catalog by provider, model or both. Results keep the
server’s order. The picker shows **Reasoning effort** for the selected
model only when that model supports it and matches your search.
**Auto** uses the model’s default. Changing models resets the level. Your
selection affects the next request and leaves running work unchanged.

Open the shield beside the model for **Permissions**. A supported paired
target can offer **Off**, **This turn** and **Session** for isolated
debugging. Session debugging includes manual and queued follow-ups in this
task. A linked handoff can request debugging for its own turn only.

**Ask when required** leaves tool approvals with you. If your server allows
automatic decisions, **Auto** applies only to tools listed in the dialog.
If that list includes `code_workspace`, Auto can authorize file edits and
checks in this task’s checkout. Debugging requires its own permission.
Your choices take effect when you send. **Revoke** turns off both session
permissions immediately on the server, including during a run. Existing
approval requests still need a separate decision.

When a task asks for approval, choose **Review actions** to inspect every
proposed action and its details. **Approve once** applies to the whole list.
**Reject** declines the request. Closing the dialog leaves it pending.
If a question also needs a reply, use **View question** and **View approval**
to switch between them. Short windows place the shield for reviewing actions
and the question mark for reading the question beside the Stop control.
Your unsent reply stays with that question.
Answering a question never grants approval.

**Reasoning** reveals each public summary where it happened between
updates and commands. A right chevron means collapsed, a down chevron
means expanded. The count belongs to that turn. Long timelines and tool
groups scroll within the conversation. Choose
**Inspect run details** from the turn menu to see the model, effort if set, start and finish
times, and available token counts. The inspector has its own summary
toggle so inspecting a run keeps your place in the chat. Tap the circle by the composer for
the latest request’s context usage. Its denominator is the usable input
budget after the output reserve. An ≈ marks a server estimate. If compaction
invalidates the old count, the indicator waits for a fresh measurement.
Run totals appear separately. Older sessions can lack this information.

While a task runs, type to reveal the clock-and-send button. It queues one
follow-up. **Up next** displays the accepted instructions and model. The
square stop button interrupts the task.

When GAIA asks a question, choose an option or write an answer in the task.
Use the expand icon to read a long question and all its choices in one scrollable
view. In a short window, **Open question** goes straight to this view. Closing
it leaves your draft intact and makes no approval decision.
On other tabs, **Reply** returns to that question. **Later** keeps your text
in the open session while work continues. **Skip** closes the question without
starting work. A reply to a completed review can start a follow-up. After a
lost confirmation, refresh to reconcile the question before replying again.

For a group of questions, use the arrows beside **1 of 3** to move between
answers. Each question keeps its own draft. **Skip** marks just that item.
You can return to it and undo the skip. Choose **Review answers**, tap any
row to edit it, then **Submit all**. This sends one response only when
every question has an answer or an explicit skip. Tool approvals stay separate.

In a call, say “Code answer” followed by your reply, or “Code skip question”.
Use “Code previous question” and “Code next question” to move around.
Say “Code review answers” to check the spoken drafts. “Code submit answers”
sends only those voice drafts. Use **Submit all** on screen to include typed
edits. If the voice draft changes while you're typing, you can keep your
version or choose **Use voice draft**.

With a remembered connection and an identified target, unsent group edits
are encrypted on this device. Otherwise they stay in memory for this pairing.

The active task shows context compaction progress and the latest result
reported by the server. Use **Organize session**
in the session list or task header to rename a session or move it to a project.
To rename a project, choose the project and open its menu again.

### SDK and managed workspace boundaries

The sibling Android repository’s `:sdk:code` module owns the Kotlin wire
types and validation for the Debug Adapter Protocol (DAP) and rebase plans.
The app’s `HttpWorkspace` sends `DebugRequest` payloads only for a shell
advertising `dap: true`. It verifies that each action advances the sequence
on the same lease and revision. `DebugActions` uses a read to reconcile a
lost response. The controls use structured snapshots from actions and reads,
without parsing terminal output or sending debugger commands as shell text.
The host advertises installed adapters with runtime IDs, supported file
extensions, run or test modes and feature flags. A legacy DAP lease with no
catalog offers Node.js and Python. An empty catalog offers no launches.
Android packages no debugger, compiler or browser engine.

The SDK’s `CodeClient` requires the rebase capability and a clean, unpublished
managed task. `RebasePlan` pins the task version, review revision, head,
base and target. `RebaseActions` retains conflict choices across preview
rounds. Only a ready preview with a changed target can reach the separate
approval step. The host validates the plan again before rewriting the task
branch. The Android app never pushes that branch as part of a rebase.

## Preview repository documents

Open **Files** and select Markdown or HTML. **Preview** renders the current
buffer, including edits made in **Source**. **Copy page** copies the file
source to the device clipboard. **Browse files** opens the file list on a
phone. On a wide screen the list stays beside the document.

Each file opens in its own tab. Swipe the tab strip or choose **Open files**
to search by filename or path. A dot marks each unsaved file. The editor
keeps the source or preview selection separately for each open file.
Returning to a preview also restores your vertical reading position.
Follow a section link to jump within the document or to a heading in
another approved file. Markdown headings get unique anchors, so you
can link to repeated headings using suffixes such as `#release-1`.
There is no fixed count limit on tabs or editable drafts. Clean inactive
files reload on demand. The phone's memory and storage still apply.

**Save** updates just the current file. Saving may advance the task version,
so the editor checks the next draft against its original file revision
and any merge base. If either changed, the local text stays available
to copy. Closing or discarding a tab leaves the other drafts intact.

CommonMark handles headings, task lists, tables and strikethrough. The
Android system WebView renders a sanitized, static document. Scripts,
images, external navigation and network access are disabled. Relative
links and up to four distinct local HTML stylesheets use the paired
checkout API. An HTML file at the checkout root can also reference a
stylesheet such as `/style.css` in that checkout. The stylesheet budget is 256 KiB. Markdown always uses
the reader theme.

### Share a browser

Open **+ → Browser** in a paired task to share a page or take control.
See [Browser on Android](docs/shared-browser.md) to set up desktop Chrome
without the Store, ask for an open tab in plain English, use `@chrome` or share tabs manually.

### Run a web app

Open **Live app** from the task tabs or tap **Run app** (▶) beside an HTML
preview. Opening a file alone never starts a browser session. Save drafts,
choose **Open snapshot**, then use **Find web apps** to select a supported
entry such as `index.html`. **Start app** runs the saved snapshot in the
host's isolated Chromium guest. A compatible host and a task with interactive
snapshot access are required. Use synthetic data and never enter secrets.

On compatible hosts the page adapts to the pane as you resize or rotate your
device. **Desktop layout** requests a 1280 × 720 browser window. **Fit pane**
switches back to the responsive layout. The size shown is in CSS pixels.
Older hosts retain a fixed desktop viewport. Renewable snapshots stay active
while the pane is in the foreground and expire after the displayed idle time.

Tap the running page to click, swipe to scroll, or use the toolbar arrows.
**Zoom in** doubles the page size. Drag to pan while zoomed or use **Fit page**
to return to the full viewport. **Page text** reveals selectable captured text.
Focus a page field before using **Send text**. Enter, Tab and **More keys**
send individual keys. **Refresh view** captures the current state without
reloading the app. The reload button starts the page over. The host updates
the image after each action. For delayed changes, turn on **Live refresh**
to capture a frame every four seconds while idle. It pauses in the background
and while you type or touch the viewer. Leaving the pane, a debugger pause
or a session error switches it off. It starts off to conserve battery. Older
browser runtimes may offer only clicks and captures. **Stop app** leaves the
snapshot open for another launch. If you opened Terminal first, its shell
also stays open. A managed snapshot opened from **Live app** requests a
debug-only session. Choose **Close snapshot** to discard the scratch copy
and return to editing, or open Terminal for a new shell.

If the connection drops after a tap or keystroke, it may have reached the
page. Use **Refresh view** to check the result before sending more input.
While the view is out of date, input and live refresh stay paused even if
you dismiss the warning. Refreshing the view does not repeat your action.

The opt-in handset test `LiveAppUiTest#runAndInteractWithSavedWebApp` uses
the isolated debug application suffix `.qa.pass24` and an ADB loopback
reverse to a disposable managed guest. Supply its reverse port as the
`liveAppPort` instrumentation argument. Place only the synthetic session ID
and a fresh grant (`id` and `token`) in the app-private `cache/live-app-lab`
via standard input. Never pass a grant on the command line. The test
consumes and removes this file. Use the responsive Field notes fixture
with a Vite `index.html`, a counter, note input, Details page and a bottom
marker. The test needs a renewable host with `browserInput` and
`browserViewport`. It checks phone and desktop layouts, switching back
without relaunching, live refresh, input, history and scroll. Delayed
navigation is checked with read-only captures. Inputs are sent only once.
For a separate recovery run on a fresh task, set the instrumentation
argument `withholdTap` to `true`. The test transport discards the first
successful click reply after the real browser handles it. The test checks
that input stays paused until a manual capture and that the page counter
increments exactly once. The QA trace flags the discarded reply.
Retrieve only synthetic screenshots from the QA cache, revoke the grant,
remove the reverse and uninstall the isolated APK after the test.

On a compatible host, pass `-e firstFrame true` to require a destination
on the first navigation response and `-e requireFrameCleanup true` to
check that Stop releases page text and image data. The QA cache contains
the synthetic screenshots and a timing trace with command names, sequences,
coordinates and HTTP statuses. The trace omits grants and entered text.

`ViewerLifecycleUiTest` is a separate offline test for the same disposable
Android package. It rotates just the QA activity, backgrounds and resumes
an unsaved file, repeatedly opens and closes Markdown and HTML pages, and
checks thumbnail sampling. Its `cache/viewer-memory.csv` reports memory
samples and weakly reachable UI objects. Those samples help detect growth
over repeated operations. Garbage collection timing varies between devices.

## Run locally

Use JDK 17 or later and the Android SDK for API 37. Check out the matching
branch of `gaia-android` next to `gaia-code-android`. During the pilot this is
`feature/gaia-code-pilot` in both repositories. The build includes the Kotlin
SDK from `../gaia-android/sdk/code` or `../android/sdk/code` and compiles
its current sources without building the Assistant or requiring publication.
If both locations exist or the SDK is elsewhere, pass
`"-PpilotSdk=<path-to-gaia-android>/sdk/code"` or set `pilotSdk` in your
user Gradle properties. Keep the SDK’s parent Android version catalog in place.

To reproduce a packaged SDK build, run
`:sdk:code:publishPilotPublicationToPilotRepository` with the Android
Assistant’s Gradle wrapper and pass
`"-PpilotRepo=<path-to-gaia-android>/sdk/code/build/repository"` to this app.
Use only one override. Republish whenever that SDK changes.

```powershell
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
Servers can allow an active pairing to renew near its expiry. The app checks
while visible, after recent interaction or with an active task open. After a
brief connection loss it retries reads without resending your instructions.
The pairing deadline limits device access. Tasks keep running on the server.
Server limits and revocation still apply. When you see the expiry notice,
save local edits before the deadline. If the pairing ends, use a new code
to return to your task history on the server.

With **Stay connected** enabled, each modified file gets its own encrypted
draft on this device. Wait for **Encrypted draft saved on this device**
before leaving. The Android Keystore protects the text, path, file digest,
task version and optional merge revision together. Only the same saved
pairing, server, host, target and task can open it. Disconnecting, changing
pairings or losing authorization removes drafts. Temporary pairings keep
file edits only in memory.

After reconnecting, choose **Review unsaved file edits** or **Files**.
**Restore draft** fetches the current file and any merge preview and
rechecks the revisions before reopening the editor. If the task changed,
choose **Check latest revision** to compare the original file and merge base.
Copy text you need from a conflicting draft before choosing **Discard draft**.
Saving successfully, discarding or undoing to the original text clears only
that file's draft. Restoring never submits a
save, shell command or approval. Pairing codes, pending decisions and
terminal transcripts stay out of storage. Server work continues while
the app is closed.

While the app stays open, an unconfirmed new task keeps its instructions,
target and model through refresh and activity recreation. **Retry** sends
the original request ID so the server can return a previously accepted task.
Changing the instructions, target or model creates a separate request.
An unchanged follow-up also reuses its request ID on the same task version.
After process death, inspect the session list before starting another task.
Task prompts and retry IDs only live in memory. The foreground app checks for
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

On hosts advertising `checkBatches`, expand **Check a group of tasks**
and select 2–8 reviews in the current project filter. **Run selected checks**
saves the reviewed versions and revisions before dispatching requests in
pairs. Each request uses its own server-issued ID. Access and the saved
group are checked before each pair. If a connection drops, reopen Linked
tasks and choose **Refresh results**. **Resume unchanged checks** skips
reviews with a new revision, version or state. An accepted request can
still fail its checks. **Forget group** removes the recovery record and
leaves running checks alone. The saved pair and group are independent.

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

On paired hosts advertising `workflows`, open **Routines → Workflow**.
Add 2–8 distinct approved routines in order. Review each definition, and
select earlier steps that must pass before it runs. Required dependencies
are locked. Remove steps from the end to change their order. **Start
workflow** sends only approved IDs, revisions, dependencies and a request
ID. Independent steps can run two at a time. A failed prerequisite blocks
its dependents. Closing the window leaves the server running the workflow.
Reopen it or refresh to see each step, then choose **Open task** for the
full review. **Cancel pending steps** leaves already running tasks alone.
After a lost response, refresh or retry the same request from the open
window. Reconnecting never resubmits a workflow.

When the server advertises `routines`, choose **Routines** in the task list.
Review the exact instructions, target, branch, host and model before **Run
once**. A checks-only routine runs the configured checks without a model.
If a prerequisite is listed, run that checks routine first. Reopen the
catalog to see its latest result. **Run once** stays disabled until the
server confirms a pass. Existing history remains available.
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
- **Task** and **Changes → Branch** show the saved revision beside its check
  results. **Checks failed** means at least one check reported a failure.
  **Checks incomplete** means a final result is missing and no check has
  failed. **No check results for this revision** can appear after editing.
  Choose **Run checks** to verify that revision. **View check output** shows
  failures first. All checks must pass for **Checks passed** to appear.
- **Changes** loads Git scopes, folds files and shows old and new line numbers.
  When multiple files change, **Filter changed files** matches paths without
  regard to letter case, including previous names. **Collapse all** and
  **Expand all** affect the matching files. **Clear filter** restores the
  full list and preserves the fold state of files outside the filter.
  **Diff options** offers wrapping, changed-word highlights, side-by-side
  review, and filters for whitespace-only edits and common import lines.
  Wrapped lines leave blank continuation gutters. Files with only additions
  or only deletions use one line-number column. Filters change the preview
  only. Use **Show all lines** to enable staging and **Clear filter** to
  restore the complete file list before approving the full change.
  Open **Unstaged** to stage a file or **Staged** to unstage it. When the
  server grants hunk actions, complete modified text files also offer
  **Stage hunk** and **Unstage hunk** beside each change. Each request binds
  the file and line range to both compared trees and the task revision.
  After a conflict, refresh and recheck the range before trying again.
  To commit, stage all changes or leave everything unstaged. Review the
  full change on **Branch**. Commit and push require separate decisions.
  For GitHub-hosted publication, review the commit in GAIA Assistant.
  Push the reviewed commit there, then separately confirm **Open draft
  pull request** with a title after verifying the destination and base.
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
  configured checks, recovery, isolated debugging and commits when authorized. They do not offer
  an arbitrary command prompt, interactive shell, checkpoint restore or push.

### Managed workspaces

These controls require an interactive managed target and the corresponding
server grants. They are hidden on local checkouts.

- **Changes → Compare revisions** compares the base, checkpoints, commit
  and current review in either direction. Both endpoints must be saved
  snapshots. Return to **Branch** to approve a change.
- **Files → Compare with target** previews the common base, current file,
  incoming branch file and automatic result. **Use in editor** only loads
  the selected text. Edit any conflict markers, then choose **Save**.
  The server verifies the task version, file digest and target branch tip.
  A stale save leaves the draft intact.
- **Terminal → Workspace extensions** lists approved recipes for this
  target. Review the image and command before running an isolated snapshot.
  Browser reports include viewport and content widths, missing alternative
  text and a tappable JPEG when available. The app displays untrusted text
  and images without opening URLs or running HTML.
  Run each approved viewport recipe individually for the same page and
  revision. **Compare viewports** lets you revisit the latest phone,
  tablet and desktop reports in memory. Choosing a capture selects its
  recipe. Each capture comes from an isolated Chromium viewport.
- **Terminal → Open terminal → Debugger** appears when the lease supports
  the Debug Adapter Protocol. Choose a host-provided runtime and mode.
  Search the checkout with **Find entry file**, **Find web apps** or
  **Find projects**, or enter a relative path. To find a prebuilt .NET
  assembly in Debug mode, search for `.dll`. Solution files mark .NET
  project directories. Select an executable C# project to launch.
  Use **Find breakpoint file** when the entry and source differ.
  The picker validates each page against the same checkout and debugger
  snapshot. Select a source line or type its number. Choose **Set
  breakpoint** before **Start debugger** to launch with that breakpoint.
  For an existing Chromium project, use `index.html` as the entry and
  `src/App.tsx` as the optional breakpoint file. For .NET, use a
  `.csproj` or `.dll` entry with a relative `.cs` source path. These
  options appear for compatible host adapters. Choosing another source
  clears the previous source’s pending breakpoints. On narrow screens,
  open **Breakpoints** to edit them while running or tap a line in
  the source view. The debugger follows the selected stack frame.
  Switch between breakpoint files to inspect them without stepping or
  resuming. When the review revision changes, the app hides the source
  until the debugger snapshot and review match again.
  You can change up to 64 breakpoints. The source view highlights the
  reported paused line when the snapshot matches the review. **Variables**,
  **Stack** and **Output** show the adapter’s structured results. Select
  **Expand inspector** for more space and **Show debugger controls** to
  return to the controls. Step in,
  out or over while paused. Continue or pause the program and choose
  **Stop debugger** when finished. Returning to the terminal keeps the
  program running. Close the terminal to release the scratch copy.
  An approved local debug-only target uses **Debug → Open snapshot**
  instead. This grant does not enable terminal commands.
- Hosts can enable TypeScript, Chromium, .NET, Go, C and C++, Rust,
  Java or other adapters independently. Available controls follow the
  selected adapter. .NET Debug is best for stepping and inspecting locals.
  Release builds can optimize away variables or combine source lines, so
  breakpoints may move to a nearby executable statement or never pause.
  If a Release adapter cannot report locals, **Variables** explains how
  to inspect the stack or try Debug. The paused frame stays available.
  While paused, choose a thread or frame in **Stack**. For more than four
  threads, select **Show threads** to expand the list above the frames.
  Open **Variables** to inspect child values or watch a variable path
  such as `cart.total`. Select **Remove** to stop watching it. The host
  limits the watch list to eight paths. Conditional breakpoints accept
  comparisons such as `count == 3`. Breakpoints apply to the selected
  file. An optional exception toggle asks the adapter to pause on errors.
- For Chromium, choose **Browser → Capture page**. Tap the image to
  select a point or enter coordinates for the current viewport.
  Choose **Click** to send the action while the program runs. Capturing
  the page alone does not interact with it.
- Launches remember the selected path, mode, runtime and initial lines
  per task. Conditional lines and expressions are discarded. Remembered connections keep these settings encrypted. Opening
  a debugger never starts a saved launch automatically.
- **Allow isolated debugging this turn** is off by default. It only
  appears on eligible targets for a new task or an immediate follow-up.
  When enabled, the coding model may inspect runtime variables, program
  output and page text during that turn. Screenshots stay in the task
  for your review. Open **Task** to see the browser evidence.
  Tap a capture to expand it. Each image identifies its source revision.
- **Changes → Branch → Preview rebase** applies to clean, unpublished,
  committed task branches when the host advertises `rebase`. Compare the
  task head, base and target before choosing how to handle each text,
  rename or binary conflict. **Keep task** selects the replayed commit.
  **Keep target** selects the upstream version including earlier replays.
  **Preview choices** includes prior choices in later rounds. Changes
  require a ready preview followed by **Review and apply → Apply rebase**.
  If the target already matches the base, the preview offers only **Close**.
  Refresh after a stale result and rerun checks after a successful rebase.

The server determines the available actions. This preview does not provide
local phone execution, a language server, PR creation, selective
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

### Media and delegation checks

`AttachmentUiTest` covers draft removal, model changes, camera orientation,
loading a saved image and supported delegation modes. On an isolated
`.qa.pass24` debug emulator, opt into the clipboard check with
`mediaClipboard=true` or test local playback with `mediaSamples=true`
and synthetic, silent `sample.wav` and `sample.mp4` files in the app cache.
The clipboard check replaces the clipboard with its own test image.

Live cases use a disposable managed target named `interactive`, limited to
automatic approval of `code_workspace`. Reverse its API port over ADB.
Supply the paired grant to the relevant private cache file over standard
input before each test. The test consumes and deletes it. Never include
grants in arguments, logs or fixtures.

- `AttachmentUiTest#sendFromNewTaskAndReloadFromServer` uses `mediaPort`,
  `mediaModel` and `cache/attachment-lab`. Set `mediaQueue=true` to check
  a second image queued during the configured check. Alternatively, set
  `mediaClips=true` with a compatible model and synthetic fixtures in
  `cache/spoken.wav` (the purple lantern beside the orange canoe) and
  `cache/colors.mp4` (red then blue). It verifies the answer and exact bytes.
- `LiveDelegationUiTest#optInAndInspectTheFinishedAssignment` uses `agentPort`,
  `agentMode` (`standard` or `team`), optional `agentModel` and `cache/agent-lab`.
  It asks two workers to evaluate separate arithmetic expressions and
  inspects their individual transcripts. On a disposable managed target
  with test-only edits enabled, `agentEdits=true` instead asks two workers
  to add separate Markdown files and the lead to import the edits. Include
  `agentSession` with an existing matching test task to inspect saved
  assignments without starting another run.

### Project handoff on a QA handset

`ProjectHandoffUiTest` runs only when given a private loopback port on the
debug package with suffix `.qa.pilot89`. Install its matching test APK.
Use a local, disposable QA server on port 24982 and an unassigned session
in review with a single changed file. The host adapter must export
`call(path, body, token)` for the same QA server, with ordinary signed-in
requests when no token is supplied, and `paired()` for a fresh Code grant.
Set `QA_TARGET` to the authorized test handset and `QA_PROJECT_PORT` to
`24982`. Pass the adapter and a file containing only the session ID.

```sh
node scripts/project-handoff.cjs /path/to/qa-adapter.mjs /path/to/session-id.txt
```

The host creates and pins a temporary project and assigns the existing
session. Android opens the project and review, checks the revision and
unpins the project. The host confirms the update, revokes the temporary
grant, removes the project, verifies the original membership and task
snapshot and closes its own ADB reverse. The project catalog version
advances. If interrupted, inspect the isolated server and revoke the
test grant before rerunning.

### Managed workspace device checks

`CheckGroupUiTest` requires a dedicated lab, an isolated `.qa.pilot89`
debug package and an ADB reverse mapping to the loopback API. For
`runAndResume`, prepare exactly three synthetic reviews with two passing
checks and one failure. Set the `groupPort` test argument and send
`{token,ids}` through stdin to the app's private `cache/check-group`.
For `runWorkflow`, set `workflowPort`, supply `{token}` to
`cache/workflow`, and use the Storefront, Catalog and Metrics checks
with a downstream step gated on the intentional Metrics failure. These
opt-in tests create real checks and tasks. Use a fresh, temporary lab
grant and revoke it in host cleanup, even when the test is interrupted.

`AdvancedWorkspaceUiTest` uses synthetic shell and Git responses to cover
debugger controls, conflict choices, explicit approval and up-to-date branches.
The SDK’s `RebaseTest` checks cumulative choices across multiple previews.
`ManagedWorkspaceUiTest` is opt-in on an Android emulator or an isolated
debug handset build with the `.qa.pilot89` application ID suffix. Use a disposable
managed Metrics task containing `hello.js`, `debug.py` and `index.html`.
Reverse a loopback port to the QA API and supply the task ID and a fresh
one-time code in the debug app’s private `cache/managed-pair` JSON file
with keys `id` and `code`. Keep both values out of command arguments and
logs. Pass the port as `managedPort` to the instrumentation runner.
Use `managedMode=viewports` on a Metrics task with the approved
`browser-metrics-phone`, `browser-metrics-tablet` and
`browser-metrics-desktop` recipes to test all three viewport reports
and switch back to the phone report. For a single recipe, set
`tablet=true` for the tablet recipe and `managedDebug=true` for a temporary
Python debug adapter. Use `managedMode=debug` for Python alone. For Node.js,
use `managedMode=node` with a dedicated QA task whose `hello.js` sets
`const count = 30;` on line 1 and logs the result on line 2. The test
steps from entry to the second-line breakpoint, verifies `count` and the
stack, then stops the debugger and closes the terminal. For a dedicated
unpublished task with a divergent upstream, `managedMode=rebase`
previews the rebase and cancels at confirmation. Three additional write
modes are restricted to emulators and isolated `.qa.pilot89` debug
builds. They require `allowFixtureWrite=android85`, a disposable
`android85` target and an unpublished QA branch. Never use these
with personal checkouts.

- `managedMode=merge-save` expects a single conflict in `note.md`.
  Its task version reads `Android revision.` and its upstream version reads
  `Android upstream.`. The test explicitly saves `Android merged.` and
  reopens the file. Run the configured checks and commit this one change.
- `managedMode=rebase-apply` previews a replay of this single commit,
  chooses the task side for conflicts, confirms the rewrite, then opens
  the file to verify the resolution. No mode pushes or publishes.
- `managedMode=rebase-matrix` replays two task commits. First, edit
  `binary116.txt` to read `Android revision.` while upstream replaces it
  with binary data. Then rename `old116.txt` to `task116.txt` while
  upstream renames it to `target116.txt`. The test resolves each conflict
  in favor of the task, checks that both choices survived preview, and
  verifies the applied base matches the approved target.
- `managedMode=adapter-<id>` uses the disposable Metrics target with
  files listed in `ManagedWorkspaceUiTest.adapters`. Each program sets
  `n` to 3 before the chosen breakpoint. These tests inspect and watch
  that value in unoptimized builds. `adapter-dotnet-release` verifies
  the first executable point without assuming optimized locals survive.
  The Chromium fixture also changes the label of a button
  at (19, 17) when clicked and verifies that the screenshot changed.
- For the isolated `android85` QA target, `managedMode=probe-c`,
  `probe-cts`, `probe-mts`, and `probe-tsx` exercise C and the other
  TypeScript entry extensions. Use `probe-test-` followed by `node`,
  `python`, `typescript`, `dotnet`, `go` or `rust` to exercise the
  **Test** selector with that runtime’s test runner. Additional probes
  cover C++ (`cc`, `cxx`), Node (`cjs`, `mjs`), Chromium (`jsx`, `js`,
  `ts`), a prebuilt .NET assembly with portable symbols (`dll`), a server
  project that references a second library (`library`) and optimized .NET
  launches (`release`, `release-project`, `test-release`). Prefix each
  name with `probe-`. The extra fixture table in `ManagedWorkspaceUiTest`
  specifies paths and executable lines. Unoptimized cases expect a paused
  frame with local `n = 3` and independently verify its watch. For Release,
  verify the frame and breakpoint because optimization can remove `n`.
- `probe-server-debug` and `probe-server-release` launch `server/Server.csproj`
  and stop at `lib/Data.cs` line 5 in a referenced library. This fixture
  uses a non-inlined method that parses the string `"3"` into `n` and
  prints it before the server starts. Debug must expose `n`. Release must
  preserve the stop and stack when the adapter declines the locals
  request. Both tests continue until the output reports the server is
  listening, then stop it and close the terminal.
- On the disposable `android85` target, `managedMode=project-browser`
  launches `index.html` and stops in `src/App.tsx` at line 4.
  `managedMode=project-dotnet` launches `Demo/Demo.csproj` and stops
  in `Demo/Program.cs` at line 2. Both inspect the same local and
  watch as the corresponding standalone fixtures. These modes require
  the project-capable browser or .NET adapter.
- `managedMode=project-workbench` is a read-only integration check for a
  disposable Metrics checkout of the GAIA Code frontend. It launches
  `apps/code-frontend/index.html`, pauses on line 36 of
  `apps/code-frontend/src/pages/Access.tsx` and checks for the `Studio`
  local. Update the fixture location if the component changes.

All other modes reject rebase application and file writes. The test consumes its one-time
input, closes the shell and revokes the grant. Optional captures use the emulator display or the active Compose root in
the isolated QA app. These tests do not capture the physical device display. `ManagedActionsTest` covers explicit saves and conflicts
with synthetic responses.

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
