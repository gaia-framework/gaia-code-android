# Workspace

Open a task and choose a tab. Use **+** to open another tool. See [Browser](shared-browser.md) for desktop Chrome or a shared Computer, and [Projects and automation](projects.md) for cross-task operations.

## Review a revision

When the server advertises `worktreeStatus`, local reviews verify the
checkout on open, refresh and foreground polling. If files have changed,
use **Changes → Branch → Rerun checks** to obtain a new review. Saving,
staging and committing are blocked while the review is stale or the agent
cannot verify it.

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
- **Changes** loads Git scopes and folds files. Unified diffs use one
  line-number column. Removed lines show the original number. Other lines
  show their number in the updated file. The `+` and `-` markers identify
  changes without relying on color. Side-by-side mode numbers each file
  independently.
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

## Interrupted tasks

With an authorized interactive target, a blocked task can offer **Inspect
retained files**. That request uses the interrupted base and task version,
loads a read-only snapshot, and opens **Changes**. Inspect the patch before
choosing **Recover checkout** at the end of the changes. Confirming verifies
the exact review revision. An incomplete patch cannot be approved. Recovery
does not resume a model turn or run checks. Run checks separately.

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

## Run a web app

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

## Managed workspaces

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
- Debugging permissions determine whether the model can inspect runtime variables, program output and page text. Review [permissions](conversations.md#permissions-and-approvals) before enabling them. Open **Task** and tap a capture to see its source revision.
- **Changes → Branch → Preview rebase** applies to clean, unpublished,
  committed task branches when the host advertises `rebase`. Compare the
  task head, base and target before choosing how to handle each text,
  rename or binary conflict. **Keep task** selects the replayed commit.
  **Keep target** selects the upstream version including earlier replays.
  **Preview choices** includes prior choices in later rounds. Changes
  require a ready preview followed by **Review and apply → Apply rebase**.
  If the target already matches the base, the preview offers only **Close**.
  Refresh after a stale result and rerun checks after a successful rebase.
