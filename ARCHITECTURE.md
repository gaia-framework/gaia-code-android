# Android architecture

The [module catalog](README.md#architecture) lists the eleven Gradle modules and their owners. Keep the two application entry points narrow. `MainActivity` supplies implementation dependencies and `CodeApp` collects state with the activity lifecycle. The handoff activity checks the source before routing a request.

## SDK integration

A Gradle composite resolves `com.gaiaframework:gaia-code-sdk` from the
sibling Android Kotlin module. The standalone SDK build reads the same
version catalog and source files as the Assistant’s `:sdk:code` project.
Its output directory is separate so both applications can build at once.
Explicit `pilotRepo` builds consume the local Maven publication instead.
See the README for checkout layout and path overrides.

## Dependency direction

- [app](app) wires the SDK adapter, storage and feature view models. The Assistant is a separate installation.
- [core:model](core/model) holds values. [core:domain](core/domain) defines workspace and device storage contracts. [core:data](core/data) implements them. Keep transport and Keystore access out of composables.
- [core:designsystem](core/designsystem) owns shared presentation. [feature:workbench](feature/workbench) composes the [tasks](feature/tasks), [review](feature/review) and [editor](feature/editor) surfaces for phone and larger windows.
- [feature:auth](feature/auth) owns pairing UI. [feature:session](feature/session) coordinates state and workspace actions. Neither a project label nor a deep link confers access.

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
system’s bounded JPEG decoder. The app keeps screenshots in memory.
Only the interactive viewport can send an explicit click.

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

See [the build guide](README.md) for producing the companion Kotlin SDK from the Android Assistant checkout and running the verification tasks.
