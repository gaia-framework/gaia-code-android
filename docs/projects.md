# Projects and automation

The Recent list keeps sessions from all projects in server order. Use
**Pinned** for saved sessions or **All projects** to select a project. Search by
project, session title, repository, branch, host, model, status or a session ID
starting with `#`. Opening a session preserves your filters. Starting a new typed
task or routine clears them so the new session is visible.

If the server advertises `turnModels` and more than one model, select a model above
the follow-up field to change it. An unchanged choice omits the override.
The task and individual turns show the model reported by the server.

**Completed** means the agent finished the run. A pending question or
approval takes priority in the task list. Open the task to inspect the
changes and check results. Completion alone does not mean that checks
passed or that changes were committed or published.

Open a recent or pinned session, search projects or start a task on an
authorized target. When multiple models are enabled, choose one before
starting the task. Tablets show sessions and task content together.

Use **Active** for queued, running or stopping tasks. **Needs you** shows
blocked tasks and tasks waiting for a reply or approval you can give. A task
waiting for both counts once. The numbers reflect your current search and project. Tap the
selected filter again to remove it, or choose **Show all statuses** when
the last matching task finishes. Switching tasks leaves other work running.

For servers with archiving, open a finished session’s menu and choose
**Archive session**. Select **Archived** to find and restore it. If the
session changes elsewhere, it automatically returns to the active list.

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
**Organize session → GitHub checks**. Results are bound to the last pushed SHA. A new local
commit can have a different SHA. Use **Refresh checks** to fetch status
again without rerunning a workflow.
