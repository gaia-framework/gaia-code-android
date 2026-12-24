# Android architecture

The [module catalog](README.md#architecture) lists the eleven Gradle modules and their owners. Keep the two application entry points narrow. `MainActivity` supplies implementation dependencies and `CodeApp` collects state with the activity lifecycle. The handoff activity checks the source before routing a request.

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

## Adding an operation

1. Extend the SDK and domain contract when transport changes. Map responses in the adapter and represent pending, successful, stale and denied results in state.
2. Place the operation in the pairing, navigation, task, review or editor action group. Use the existing session store and view model scope. Keep effects out of recomposition.
3. Render immutable state in Compose. Send user intent back to the view model. Rotation and resize may rebuild UI without repeating a submission.
4. Handle session changes before updating the visible task. Keep a typed pairing code ephemeral. Recheck authorization on resume before displaying private data. A rejected handoff must issue no task detail request.
5. Test state with an injected adapter and exercise the public entry point in instrumented tests. Check narrow windows, tablet resizing, background completion, process restart, wrong account and revocation. Use synthetic repositories for scale tests.

See [the build guide](README.md) for producing the companion Kotlin SDK from the Android Assistant checkout and running the verification tasks.
