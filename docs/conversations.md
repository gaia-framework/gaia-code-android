# Conversations

[Pair your device](connection.md) and open a task. Changing the model, granting tool access and approving a pending operation are distinct actions.

## Start with a chat

On servers offering optional repositories, tap **New session**, enter a
message and tap **Start chat**. This uses text only. There is no checkout
or check status. Choose a repository first if you want to start with code.

In a chat, **Choose repository** lets you select an approved repository
and host. Review the starting branch, task branch and workspace access.
Enter instructions and tap **Attach and send** to continue the same
conversation with that checkout. Suggestions never attach automatically.
Cancel to keep chatting. After attaching, start another session to switch
repositories. Servers requiring a repository keep the **New task** flow.

## Import a GitHub repository

On servers that allow imports, choose **New session → Import from GitHub**.
If the list is empty, you can also start from **Import from GitHub** on
the sessions screen. Connect GitHub in GAIA Assistant and reload the
list if prompted. Search by owner or repository name and review the
visibility and default branch before you confirm **Import**.

GAIA copies the repository to your server for Managed Docker. Tap **Use**
from the imported list in a new session to select it. Review the starting
branch and workspace access before sending. Importing alone does not start
a task, grant full access, or publish changes.

Open **Settings → GitHub repositories → Imported** to manage these copies.
**Refresh** updates the source for new tasks and leaves existing checkouts
unchanged. Finish active tasks and close the repository before choosing
**Remove**. Removing the import makes its sessions unavailable in GAIA.
It leaves the GitHub repository intact.

## Models and attachments

Tap the model on a new task, follow-up, queued request or linked handoff.
Search the server’s catalog by provider, model or both. Results keep the
server’s order. The picker shows **Reasoning effort** for the selected
model only when that model supports it and matches your search.
**Auto** uses the model’s default. Changing models resets the level. Your
selection affects the next request and leaves running work unchanged.

On servers with multimodal models, tap **+** in Instructions
or the follow-up field for photos, audio or video. Paste a copied image from
the same menu or press Ctrl+V. Tap a thumbnail or filename to preview it.
Use the close icon to remove a draft item. Include a text instruction.
The model advertises which formats it accepts. If changing models makes an
attachment incompatible, switch back or remove the file to continue.
Attachments sent while the agent is working go into a queued follow-up.
After reconnecting, open the task to see the original files alongside the
prompt. Unsent files remain local to the current pairing.

## Delegate to agents

When the server supports delegation, open **New task**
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

## Steer or queue work

During a run, type an instruction and choose **Steer** to guide the ongoing work. **Queue** schedules a follow-up with the selected model. **Up next** shows the accepted request. The available actions depend on the task and server. Attachments belong to follow-ups.

The square **Stop** button requests cancellation. If confirmation is delayed, wait for the status check. Review the current task before retrying.

## Permissions and approvals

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

## Answer questions

When GAIA asks a question, choose an option or type in **Your reply**.
Review your answer before tapping the up arrow to send it. The note below
the field explains what happens if the task finishes before you reply.
At larger font sizes or in narrow windows, **Skip** and the send button move
below the field to leave room for your answer.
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

## Inspect activity and context

Tap **Working for** or **Worked for** to expand a turn’s progress updates.
The latest group of tools stays visible. Expand a group to see files, line
counts, commands and their status. Tap an edit to see its captured patch or
a command to see its captured output. Copy the patch, command or output separately.
In a verified interactive review, the open-file arrow goes to the current
checkout. It can differ from the changes recorded in the conversation.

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

The active task shows context compaction progress and the latest result
reported by the server. Use **Organize session**
in the session list or task header to rename a session or move it to a project.
To rename a project, choose the project and open its menu again.

## Speech and voice calls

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
