# Connection and recovery

## Pair a device

Install a [verified release APK](release.md#verify-a-download) or a local debug build.
Request a one-time code from your signed-in Assistant.

- On Android, open **More → Code** and tap **Pair** (the devices icon).
- On the web, open **Code → Devices → Pair GAIA Code**. Review existing
  connections under **Code → Devices → Paired sessions**.

Enter the trusted server URL and one-time code in the standalone app. The release configuration
requires HTTPS. For a disposable emulator, the debug build also accepts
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

## Recover edits after reconnecting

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

## Resolve an interrupted submission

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

Install GAIA Code and pair it to the same account and server. Select **Open
in GAIA Code** in the Assistant. Apps signed by the same key use the
signature-protected receiver with an opaque session ID and a digest of the
server address. The Assistant also recognizes the separately signed official
Code app by its signing certificate and opens the session link directly
in that package. Older APKs may only support the same-key route.

A link such as `gaia-code://session/plan_1` requests navigation only. Each
ID has 1–128 ASCII letters, digits, underscores or hyphens. Links cannot
choose a server, carry credentials, grant access or run a command. GAIA Code
checks its pairing, refreshes capabilities and membership, then opens the
current authorized snapshot. Pending requests expire after three minutes
in memory. Finish a draft or terminal session before switching tasks.

If the app is unavailable, the Assistant offers a link to the Code web
client when your server advertises a valid HTTPS origin. Otherwise, choose
**How to open in GAIA Code**, pair the app and find your session by title.

See [Conversations](conversations.md) for queued requests, approval decisions and calls.
