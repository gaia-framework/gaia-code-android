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
Leave the checkbox off on shared devices. You can work until your
temporary pairing ends or the app process stops. Closing the app does
not stop a server task.

## Stay signed in on a personal device

1. Enter the server address and move to **Pairing code**. A supporting
   server offers **Stay signed in on this device**. Review the device name
   and inactivity period before selecting it.
2. Enter the one-time code and connect. In GAIA Assistant, open
   **More → Code → Pair → Paired devices**. Check the server and account,
   then compare all six digits. Approve only your own request. If offered,
   **Stay signed in until removed** is optional. A request expires after
   five minutes.
3. In Code, tap **I’ve approved**. On future launches, unlock your device.
   Code obtains fresh access and checks task membership before opening
   the selected task. If the device cannot save the connection securely,
   choose temporary access or cancel.
4. If a sensitive operation needs recent authentication, sign in again in
   Assistant and use **Verify again** for this device. Reconnect and check
   the task before submitting the operation. Reconnection sends no task
   commands.

Leaving a running task open does not keep you signed in indefinitely.
After idle access expires, return to the app or tap **Retry saved
connection**. Your task can continue on the server. Code restores unsent
follow-up text only after checking access to the same task and workspace.
It never sends a recovered draft. Reattach files and check the latest task
activity before sending, especially after a network interruption.

A network outage or locked key keeps encrypted drafts in place. Retry
after unlocking or when the server is available. A denied workspace stays
hidden. Losing the key or removing this device requires a new pairing.
To change accounts or servers, save your edits, then **Sign out and forget
this device**. This deletes local drafts and keys. Offline removal queues
a signed removal request. Open the app again online to deliver it, or use
Assistant’s **Remove** immediately if your device is lost. Signing out of
the approving Assistant session also revokes linked Code devices.

## Older servers and saved temporary sessions

A saved expiring pairing stays bound to its original server and account.
Save your edits before disconnecting to request trusted sign-in. Existing
pairings are never silently promoted.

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

With **Stay signed in** or a saved expiring pairing, each modified file
gets its own encrypted draft on this device. Wait for **Encrypted draft
saved on this device** before leaving. Android Keystore protects the text,
path, digest, task version and optional merge revision together. The same
server, device grant, host, target and task are required to open a draft.
Losing access to one workspace hides it. Verified device revocation or
sign-out removes local drafts. Unsaved temporary pairings keep edits in
memory only.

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

## Recover a failed task

Open a failed task to see which stage failed. **View changes** shows a
saved diff when available. For a completed check, inspect the output
before choosing **Rerun checks**. If the host could not finish verification,
**Retry check** runs only the configured check against the saved revision.
The server must support this action and confirm that the checkout is
current. Reconnect and refresh after the host goes offline or the checkout
changes. If the result is unknown, inspect activity before taking action.

Choose **Continue** to focus the task's composer. Review your text before
sending. Sending starts a new turn in this session. An unavailable checkout
may require a new task.

Choose **Acknowledge failure** on the card or in **Organize session** to
clear this alert on your devices and keep the work in Recent. The failed
status, check output, changes and history remain available. **Undo
acknowledgment** restores the alert. A new failure, question, approval
or blocker can still need attention.

**Archive session** puts the current inactive version in Archived. Open
**Archived** to find it under the current search and project, then choose
**Restore session**. Newer versions reappear in Recent automatically.
Older servers may offer fewer recovery actions.

## Resolve an interrupted submission

While the app stays open, an unconfirmed new task keeps its instructions,
target and model through refresh and activity recreation. **Retry** sends
the original request ID so the server can return a previously accepted task.
Changing the instructions, target or model creates a separate request.
An unchanged follow-up also reuses its request ID on the same task version.
After process death, inspect the session list before starting another task.
New task prompts and retry IDs only live in memory. The foreground app checks for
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
