# Android architecture

The application uses Kotlin, Jetpack Compose and MVVM. The [build guide](development.md) explains how to resolve the Kotlin SDK independently of the Assistant application.

## Modules

`MainActivity` constructs the two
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

## Source layout

Each module uses Kotlin packages beneath its namespace. The workbench state,
store and ViewModel are the entry points in `feature:session`. Open the related
packages for `conversation`, `projects`, `checks`, `connection`, `review`,
`editor`, `browser`, `agents`, `media` or `speech` when changing how an action
updates state. The corresponding Compose surfaces are in `feature:tasks`,
`feature:editor` and `feature:review`. The shared remote browser and live app
preview have separate `browser` and `preview` packages.

`core:data` separates the network adapter, encrypted storage and speech
device. Module tests follow their feature packages. Cross-module unit and
device tests live under `app/src/test` and `app/src/androidTest`, grouped by
workflow with reusable test scaffolding in `fixtures`.

## Conversation

### Attachments

`feature:tasks/media` uses the Android photo and document pickers and explicit
clipboard actions. A selection carries a temporary read grant. The ViewModel
binds its callback to the original task or creation sheet and ignores a stale
selection. `feature:session/media` owns upload progress and validates the
chosen model and byte budgets before sending any files. Drafts retain the
original generated IDs on retry. Only references accompany the task, turn or
queue request. Text steering uses a separate request.

The shared Kotlin SDK streams 192 KiB blocks through the paired Code
transport. Each acknowledgement must advance by exactly the bytes sent.
Only visible image thumbnails and explicitly opened previews load original
bytes. Decoding uses bounded parallelism and subsampling. Players release
their native buffers and anonymous backing memory when the preview closes.
Media and picker URIs stay out of preferences, files and navigation state.

### Delegation

`feature:tasks/agents` lists supported delegation modes when starting a
task. Delegation starts off. Enabling it selects shared files only when the
server advertises `agentEdits` and `sharedAgentEdits`. Local targets also
require `localAgentEdits`. Other deployments default to advice only.
Text and voice task creation both revalidate the selected mode and target.
The workspace choice controls both `agentEdits` and `agentWorkspace`, so
advice-only requests omit both. Changing mode or target recalculates the
default, and retries include the workspace choice in the draft identity.

The turn summary opens an agent list or goes directly to a single assignment.
`feature:session/agents` binds the detail view to the current pairing, task,
visible activity and agent. A stale response cannot cross those boundaries.
The detail view loads public messages on demand and follows the latest page
only while the assignment is active and the screen is resumed. Earlier
pages use opaque cursors. At most four pages stay in memory, and cursors
allow page-by-page navigation back to the present. Older servers without
transcripts still display saved assignments, summaries and agent context.
The worker details distinguish direct edits from worktrees awaiting import.
Changed paths in a separate checkout are never opened in the lead workspace
by assuming both files have the same contents.

### Workspace and navigation

The pinned Task tab retains the conversation scroll position while changing
tools. The add menu opens or focuses one tab per available tool. Closing a
tab returns to the task. Changes to checkout, authorization or session
identity clear incompatible selection state. At standard text scale, tools can open beside the conversation from 840 dp
wide if there is at least 312 dp of usable height. Enlarged text increases
the minimum width. Users can expand the workspace. In compact windows the
selected tab occupies the available width. A short window, including one
resized for a keyboard, prioritizes the composer while continuing to load
visible turns.

The HTTP connection decodes session lists, project catalogs and task details
on a worker dispatcher. The session store applies those results on the UI
thread. The sidebar reuses its grouped list until the sessions, filters,
project catalog or archive access change.

While a tablet displays a task beside its session list, the visible list
refreshes every five seconds if other tasks are running or awaiting input.
One paged list read covers all of them. Only the selected task gets detail
requests. Leaving the foreground or hiding the sidebar stops that loop.
Passive updates preserve row order and keep the selected detail authoritative
for its summary. A manual refresh restores server order. Background list
errors leave the editor usable, but an access denial clears the pairing.

### Session counts and recovery

The session index deduplicates loaded pages by ID and highest version.
Search and project scope apply before the split between inactive sessions
with a matching archive version and the remaining sessions. Archived has
a separate count and restore action. The All, Needs you, Ready for review,
Active and Pinned chips use the same recent rows. A session with pending
approval can be active and need attention at once. Grouping a child under
its parent in Recent never removes it from its matching status filter.
Linked tasks use current summaries and organization data for alerts.

The initial list waits for archive metadata when supported. On failure it
offers a retry. Later refreshes replace summaries and the project catalog
together. Acknowledgment records the occurrence ID on the user's project
assignment. It leaves the archive version and review evidence untouched.
Conflicts refresh the latest state without repeating the write.

The SDK gates failed verification retries on server support, review access,
target, check evidence and revision. The client also checks current branch
scope and checkout freshness. The check-only action carries the request
ID, session version, revision and failure ID. A separate new turn requires
an explicit send. Failed tasks stay ineligible for publication and batch
review actions.

### Long histories

The transcript is a lazy list keyed by absolute turn number. Starting near
the latest turn keeps the first frame independent of total session length.
Readers can scroll in both directions. The newest turns stay in the live
task response. The viewer loads visible turns first, then prefetches nearby
turns on both sides in pages of 40 and retains at most four historical pages.
During a fling, the current request can finish while the latest viewport
replaces intermediate scroll positions. Loading does not reposition the list.
Only finalized turns enter this cache. Opening and dismissing New task
keeps the visible pages. Switching tasks, changing host or target, or losing
access invalidates the cache and outstanding reads. Failed page loads offer a
retry in place. Older servers that return full histories still work with
the lazy list, but need the paged API for bounded transfers.

Recorded calls use a separate 80-message window under one collapsed
**Call history** control. Its paging controls stay inside the disclosure.
The speech catalog and its optional `historyEnabled` flag are read together
off the UI thread. A disabled host skips transcript requests on each task
change. Older hosts can still return saved calls without live providers.
Returning from another tool preserves the chosen earlier page. **Add to draft**
checks the current task, the visible transcript page and the combined
4,000-character limit before appending a message.
The active call transcript remains visible independently and folds into
the history when the call ends.

### Speech, voice calls and delegation

The paired Android repository creates a Kotlin `CodeSpeech` client on its
existing authenticated transport. `SpeechActions` owns discovery, playback
and call state in a separate flow so media does not block task actions.
`AndroidSpeechDevice` stores only theme and provider selections under a
server/account key. Read aloud requests a saved turn by index and plays its
parts sequentially. Replay requests the saved clip by message ID. Both use
an in-memory media source. No audio or transcript is stored in preferences.

`VoiceStream` exchanges 24 kHz mono PCM16 in 120 ms blocks. Only one exchange
can run at a time. A transient connection failure or HTTP 502, 503 or 504
allows up to three retries with the same body and sequence within a 10-second
deadline. Muting releases capture, drops queued input and invalidates pending
microphone retries. Playback is bounded and interruption clears pending
output. The call bar stays visible across the current task’s tabs. Switching
tabs stops playback of individual clips without ending the call. Leaving
the task, losing focus, disconnecting or backgrounding closes audio.
The controller attempts a bounded server stop even after local cancellation.
The Android runtime permission prompt only follows an explicit call start.

A call binds to one existing task or one validated new-task selection. The
new-task selection includes the authorized target, coding model, supported
reasoning, eligible session permissions and active project. A local target
also requires a fresh inspected base. Voice commands and approvals execute
on the server. The client never interprets a transcript as consent. The
session store validates the returned task ID, target and checkout before
moving the conversation to that task with the call and unsent draft intact.
Changing tasks outside this transition disconnects the audio.

The conversation renders call messages lazily alongside the working timeline.
During a call, the pinned controls sit above the scroll area so ordinary
question, approval and composer actions remain available. Saved calls are
collapsed on reopening. A public call identifier groups messages independently
of the live transport. A stable sort by spoken time keeps late transcripts in
order. When adjacent status and spoken messages in that call differ only by
whitespace and are within 30 seconds of each other, they share a row.
The server's text and formatting are retained. The actual recording ID stays
available to replay. The original messages are never rewritten. Shared audio
buttons use distinct accessibility labels for reading a task summary and
playing a saved reply. The latter sends only the session ID and assistant
message ID. A cancelled exchange cannot attach transcripts or a task to the
next conversation. An orderly remote close drains the playback queue while
a local hangup interrupts it. Follow-ups and grouped answer drafts
belong to a single pairing, host, target and task. Changing the pairing clears them.

### Activity and task permissions

The session detail is the source of truth for turn activity. The transcript
shows progress and tool descriptions separately from optional public summaries.
The composer uses only the last turn’s request snapshot. Run totals have
their own labels in the inspector. The active
turn’s clock uses the server start time and pauses UI updates offscreen.
Completed turns use the recorded finish time.

Only consecutive structured tool entries form a group. Details load on
expansion, independently of task writes. The view verifies the current
connection, checkout, run and entry before accepting a capture. Collapsing
the row discards its text. The inline patch shares the review renderer
without enabling review mutations. File links use the editor’s existing
checkout validation.

The combined model and reasoning picker uses the same SDK capability list on new
tasks, follow-ups, queued requests and linked handoffs. A draft choice is
bound to its model. Switching models drops it. The previous turn’s effort
applies only to that model and only while advertised. An explicit Auto
choice overrides that inheritance. Inspect run reads the recorded value
from the selected turn.

An older host or linked handoff accepts explicit one-turn debugging only.
Paired hosts can advertise session-scoped debugging and a per-target list
of tools eligible for automatic approval. Defaults are off. The composer
keeps unsent settings separate from the saved grant and binds retries to
all permission flags. A manual turn includes its explicit choice. The queue
sends no permission fields and uses the server’s current task grant. Side
chat, linked handoffs and routines never copy session permissions.
Revocation sends only two false flags and the displayed task version.
A conflict refreshes the task without replaying the decision.

The activity disclosure inserts public reasoning summaries in their server
order. A count belongs to one run. The inspector and timeline save their
open state independently. The elapsed timer updates only the turn header.
Collapsed timelines compose the latest tool group and active progress line.
Large expanded timelines and tool groups use a bounded virtualized viewport
with every entry still accessible. Output and patch captures leave memory
when their detail rows leave composition. Last-request usage is hidden if a
newer compaction invalidates it. The app never derives a percentage from run totals.

The composer shows a ring in a 48 dp button. TalkBack receives a single
description with the last request’s percentage and measurement accuracy.
Tapping the button shows the context breakdown and a link to inspect the
entire run. In narrow windows or with enlarged text the model selector
can move above the primary actions.

Pending tool approvals are independent of permissions and questions.
If both are pending, a single card initially displays the approval. Switching
cards does not send anything. The same question ID keeps its unsent reply
when a refreshed task adds or removes an approval. The two requests have
distinct IDs and endpoints. While either decision is unconfirmed the app
blocks both submissions until a fresh snapshot arrives.
The dialog belongs to a specific task and proposal. A changed proposal
closes it. A decision sends only its ID and the explicit choice.
Conflicts trigger a detail refresh. After an uncertain result, refresh
before making another choice. No retry path replays the decision.

Grouped clarifications use the same question endpoint and approval boundary.
The SDK verifies the ordered item IDs and one reply or explicit skip per item.
The session owns the page and edits so inline, expanded and voice interaction
share a review step. Server drafts flow through to untouched items. Typed
edits stay local until submission, including empty edits and explicit skips.
When the user remembers a pairing, `QuestionRecovery` coalesces writes to
a separate grant-bound Keystore record per task. It restores only matching
group and item IDs, clears resolved or replaced groups, and forgets all
records on disconnect. Voice-only drafts are never copied into that record.

### Remembered devices

`DevicePairing` coordinates Assistant approval, restart recovery and
sign-out. Only the server's enabled public policy exposes the trusted
option. `AndroidDeviceVault` generates an Android Keystore P-256 signing
key per enrollment, checks device lock state and seals the server and
grant ID with a removal-only receipt. The [platform unlock requirement](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder#setUnlockedDeviceRequired(boolean))
is also applied on Android 15 and later. The SDK verifies the challenge
purpose and device ID before signing. Access tokens stay in memory.

The v2 draft key and stable, authenticated grant reference keep drafts
independent of token replacement. Legacy saved grants continue to use
their own key and original ciphertext until expiry or explicit removal.
This avoids transferring drafts to another account at the same URL.
Do not replace an active legacy grant in place. Use a new approval
after saving work and disconnecting.

`TrustedConnection` serializes renewal before writes and during active
foreground use. Foreground renewal requires recent user input. A running
task, a visibility tick or an unattended read at expiry cannot renew
access. A fresh login reloads capabilities and allowed tasks.
`FollowUpRecovery` saves plain follow-up text under the enrolled device
draft key and checks the current task, server, host and allowed target
again before restoring it. Attachments, request IDs and send actions stay
out of that record.
Permission denial hides private workspace data. Network and key-lock
failures retain the protected records. No interrupted command is replayed.
The only queued request on sign-out is a signed, purpose-bound removal
receipt. The next foreground connection retries delivery.

For local development, select the sibling GAIA Android SDK containing
`CodeDevices` with `-PpilotSdk=../gaia-android/sdk/code`. Before publishing
a build, follow the [SDK pin procedure](development.md).

### Temporary pairing

Pairing renewal is opt-in on the server. During the final five minutes
(or halfway through a shorter remaining lifetime), a resumed workbench
can renew after recent user input or while showing an active task.
The first interaction after idle checks immediately. Only one renewal can
be in flight. After a transient network error, HTTP 408 or a server error,
the next three eligible attempts wait at least 10, 30 and 60 seconds.
The original deadline stays in force until the server confirms renewal.
HTTP 401 and 403 immediately clear access. Remembered pairings store the confirmed
expiry in a separate encrypted record bound to the server and original
grant envelope. This preserves the draft encryption binding across renewal.

Queue and stop operations carry the observed attempt ID. A pending queue
command keeps its request ID for an explicit retry. A refreshed snapshot with
the same attempt, queued text, model and effort clears the submitted draft.
A changed draft stays intact. Transient read failures keep the last snapshot
visible while polling reconnects. Polling never sends instructions.

## Editor tabs and recovery

`WorkbenchState` separates the active file from inactive edits. `FileEdit`
holds one file's base, text, task version, merge details and protection
status. The tab strip renders visible paths lazily. Clean inactive tabs
retain their path and display preference without retaining the file body.
Task actions check all unsaved changes. File actions target the selected path.

The document reader parses and assembles pages away from the UI thread.
`DocumentLinks` assigns Markdown heading IDs and maps opaque link indexes to
checkout paths and optional sections. Same-page jumps use browser anchors.
Cross-file jumps go through the editor's usual task and file checks.
The WebView stays offline and uses no JavaScript. HTML can load styles
through the editor, which prefers unsaved buffers. At most one file
preview is mounted. On release only its vertical offset is stored in
the workbench state, and closing the tab drops the offset.

`DraftRecovery` coalesces writes by checkout and path, then serializes
them through the grant vault. The vault uses a separate opaque preferences
key per file. Filenames stay inside the sealed record. The previous single
draft remains readable in its original slot. Saving or discarding one file
does not cancel the writer for another file. Disconnect clears both formats.

Before restoring, `EditorActions` fetches the authorized file and compares
its digest and any merge base. A save to a sibling file can advance the
task version. A matching file can then be rebound without sending a write.
A conflict preserves the text for review and keeps Save disabled.

## SDK integration

A Gradle composite resolves `com.gaiaframework:gaia-code-sdk` from the
sibling Android Kotlin module. The standalone SDK build reads the same
version catalog and source files as the Assistant’s `:sdk:code` project.
Its output directory is separate so both applications can build at once.
Explicit `pilotRepo` builds consume the local Maven publication instead.
See [Development](development.md) for checkout layout and path overrides.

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

`NewTask` keeps the selected workspace in memory until creation. The text
and voice commands validate it against the target’s approved bases,
`accessModes`, `relatedTargetIds` and the server’s `customBranches` flag.
The picker reads `GET code/targets/{targetId}/branches` each time it opens.
Search filters up to 500 returned names on device. A missing endpoint
falls back to `baseBranches` for Managed Docker or the configured base
for a Local Agent. Android discards delayed responses when the account,
target or task sheet changes. Selecting a different base clears the
voice checkout. Voice startup inspects `repositories/status` with the
selected `baseBranch` before sending its revision as `expectedBase`.
Defaults omit `baseBranch`, `accessMode` and `additionalTargetIds` on the
wire. An explicit empty `additionalTargetIds` restricts the request to the
primary repository. Voice creation refuses full access. A retry retains its
request ID only for the same workspace and input. The server chooses a
generated name if `branchName` is absent.

`SessionOverview` groups recent sessions by `parentTaskId` after filtering.
The primary task’s `relatedTasks` provides the repository list. Opening a
child rechecks task membership before loading its detail. Markdown PR links
must match the structured GitHub destinations and PR numbers before they
become interactive. The settings shortcut resolves `/integrations/github`
against the HTTPS origin of the paired API.

The [publication flow](workspace.md#task-branches-and-github) uses
`CodeAction.available` in the Kotlin SDK and the paired app's `canConfirm`
guard before rendering and again at submission. GitHub actions require both
the capability and explicit session `githubActions`. An empty list or a
legacy response without the field grants no paired GitHub publication.
The client sends a `CodeDecision` with a session version, review revision
and request ID. A merge also sends the exact branch the user typed.
The backend validates the current checkout and destination. No GitHub
credential or arbitrary Git command passes through the Android UI.

Only a direct **Send follow-up** from the main composer can include
`githubHead` in a turn request. The displayed session must still match
the current review and its commit must match the pushed SHA. This lets
the agent inspect hosted checks on a branch even before a PR exists.
The field binds the message to that commit. It grants no permissions.
The server checks the host’s `github.allowChatReady` and
`github.allowChatMerge` settings separately. Merging also requires
`github.allowMerge`. The client does not parse chat instructions.
Queued messages, side chats, voice, handoffs and generated turns omit
the field.

The SDK’s `CodeClient` requires the rebase capability and a clean, unpublished
managed task. `RebasePlan` pins the task version, review revision, head,
base and target. `RebaseActions` retains conflict choices across preview
rounds. Only a ready preview with a changed target can reach the separate
approval step. The host validates the plan again before rewriting the task
branch. The Android app never pushes that branch as part of a rebase.

## Dependency direction

- [app](../app) wires the SDK adapter, storage and feature view models. The Assistant is a separate installation.
- [core:model](../core/model) holds values. [core:domain](../core/domain) defines workspace and device storage contracts. [core:data](../core/data) implements them. Keep transport and Keystore access out of composables.
- [core:designsystem](../core/designsystem) owns shared presentation. [feature:workbench](../feature/workbench) composes the [tasks](../feature/tasks), [review](../feature/review) and [editor](../feature/editor) surfaces for phone and larger windows.
- [feature:auth](../feature/auth) owns pairing UI. [feature:session](../feature/session) coordinates state and workspace actions. Neither a project label nor a deep link confers access.

## Linked reviews

`LinkedActions` owns the comparison inside `WorkbenchViewModel`. The
`LinkedTasks` state holds the two selections, review snapshots and one
destination draft in memory. `LinkedRequests` resolves each task separately
inside the store operation. Losing a single acknowledgement preserves its
original SDK command for explicit retry. A revoked pairing clears both.
When the server advertises `linkedChecks`, validate both saved task IDs,
versions and review revisions before dispatching a new pair. Recovery
reuses only matching saved requests after the user chooses to resume.
The SDK project record carries no handoff text or file contents.

## Managed workspace controls

`ReviewActions` binds a read-only comparison to two saved revisions.
`ManagedActions` keeps the current file digest and the target tip together
for explicit merge saves. Guest commands come from the approved SDK catalog.
The report stays in memory and the image decoder checks type, dimensions
and pixel count before decoding.

`DebugActions` binds the SDK’s typed actions to a shell lease and sequence.
The shell’s `dap` field gates the debugger. Both action replies and reads
carry structured adapter snapshots. Source, variables, frames and controls
derive from these snapshots. A missing response permits a read to reconcile
the sequence. An increased sequence alone does not prove the command ran.
A recovered launch must match the requested runtime and path. Other
uncertain actions surface an error after refreshing the snapshot.
Never replay a debugger command on reconnect.

The shell supplies the runtime catalog. Each descriptor provides its
extension list, supported modes and capabilities. The Kotlin SDK validates
requests against the current pause state and object references. A local
debug-only lease excludes line input and interrupt operations. Launch
preferences contain only the path, mode, runtime ID and initial line
numbers for unconditional breakpoints. A remembered pairing encrypts those settings with the existing
vault. Opening a lease restores the form without starting a process.

`TaskActions` forwards one-turn debugging consent only for an eligible
target. Changing the target, model or task version invalidates the choice.
Task evidence and the interactive Chromium viewport share the design
system’s bounded JPEG decoder. One off-main decoder serves the app. Evidence
thumbnails decode at their display size before an expanded view requests
the larger image. Live frames retain the last drawn bitmap until the next
frame is ready. Screenshots stay in memory and are never saved with drafts.

Each static HTML or Markdown preview owns a WebView while visible. Only that
view pauses with the activity. Releasing the preview unregisters its lifecycle
observer, clears layout, scroll and download listeners, detaches the client
that references the document and stops rendering before destroying the view.
The task retains reading positions for open tabs and unsaved edits separately.

The **Live app** tab and the debugger share a single host browser and the
same exact-sequence lease. Opening an HTML document never starts a process.
Opening from Live app requests a debug-only snapshot on managed hosts.
An already open terminal keeps its original lease. Explicit launch runs a
supported entry from the checked snapshot. The terminal and Live app tabs
share foreground lease polling. Each interaction returns
a new frame, decoded off the UI thread. The viewer maps touches onto the
acknowledged guest dimensions, while the debugger retains a coordinate editor.
On hosts advertising `browserViewport`, launch and debounced resizes use
the pane's dimensions in dp as CSS pixels. Keyboard changes, in-flight actions
and active gestures postpone resizing. The desktop preset and older guests
use 1280 × 720. Invalid frame sizes never enable inputs. Renewable leases
schedule foreground reads at half the idle timeout or one minute, whichever
is shorter. Backgrounding the app pauses these reads.
Both support a manual capture for delayed changes. The Live app switch
reuses the existing resumed-only polling loop instead of starting another
timer. An automatic capture must still have the same visible, running lease
and a verified checkout. A busy operation, gesture or pending text postpones
the next capture. The preference is local to one pane. Extended input requires
the `browserInput` feature and a compatible guest. Commands are never replayed
after a missed response. Typed text stays out of saved state and draft storage.

The transport marks each POST body as single-use, including when a server
returns HTTP 503 with an immediate retry hint. Diagnostics accept only known
reason codes from a bounded response preview and discard the response text.
After an unconfirmed input, both browser surfaces block further actions on
that lease until a manual capture supplies a new frame. Dismissing an alert
or moving between panes cannot make an old frame interactive again.

`RebaseActions` retains a preview with the original task and cumulative
conflict choices. The SDK checks each preview against the original head,
base and target. Only a ready plan with an explicit UI confirmation can
reach the apply endpoint. A task version change invalidates the plan.

## Adding an operation

1. Extend the SDK and domain contract when transport changes. Map responses in the adapter and represent pending, successful, stale and denied results in state.
2. Place the operation in the pairing, navigation, task, review or editor action group. Use the existing session store and view model scope. Keep effects out of recomposition.
3. Render immutable state in Compose. Send user intent back to the view model. Rotation and resize may rebuild UI without repeating a submission.
4. Handle session changes before updating the visible task. Keep a typed pairing code ephemeral. Recheck authorization on resume before displaying private data. A rejected handoff must issue no task detail request.
5. Test state with an injected adapter and exercise the public entry point in instrumented tests. Check narrow windows, tablet resizing, background completion, process restart, wrong account and revocation. Use synthetic repositories for scale tests.
