# GAIA Code for Android changes

## Unreleased

## v0.4.0

- Inspect saved changes after an interrupted check. On supported servers,
  retry just the check or acknowledge the failure and keep the session in
  Recent. Continue opens the existing composer without sending anything.
- Session counts and linked-task alerts now respect archived versions and
  cleared failure alerts. Open Archived to find and restore a session.

- On supported servers, choose **Stay signed in on this device** and approve
  the matching code in Assistant. Reconnect after restarts with Android
  Keystore and keep encrypted drafts through access-token rotation.
- A running task no longer keeps trusted access alive while you are away.
  Return to the same authorized task to recover unsent follow-up text.
- Sign out offline to forget this installation and send its removal request
  when the app can reconnect.

## v0.3.0

- Start a text chat on supported servers and attach a repository later. Search approved GitHub repositories and manage imports for Managed Docker.
- Find both the Chrome Web Store link and the local setup guide in the browser dialog.
- Choose a new task branch on supported hosts. Push reviewed commits to GitHub, open drafts, mark them ready and confirm merges separately when authorized.
- Ask about a linked pull request from the main task conversation. Direct follow-ups identify the reviewed push on supported GitHub hosts.
- Expand the PR row in Changes to inspect the push and GitHub checks. Compare pull requests across Linked tasks without leaving the pair.
- Keep one primary conversation in Recent. Search **Repositories** by name, host or branch and open each task’s diff, checks or verified PR.
- Search live starting branches on Managed Docker and Local Agent hosts. Choose a separate task branch, repository scope and workspace permissions when supported. Manage GitHub through the paired Assistant.
- Use the conversation to request publication or open **Changes** for manual decisions. Review notes stay in GAIA.

## v0.2.0

- Keep Connect within reach above the keyboard and make it easier to clear a task search.
- Navigate grouped questions on narrow screens and see task status in the list.
- View token counts together in Run details when the window has enough room.
- Require HTTPS in release builds and verify the signing certificate and package version for release APKs.

## v0.1.0

- Pair with a GAIA server to start coding tasks or resume an existing session on a phone or tablet.
- Steer an active run, answer questions, approve workspace actions and inspect agents, tool activity and diffs.
- Edit files, use the terminal and preview repository documents in the adaptive workbench.
- Use supported voice, media and desktop browser features when the paired server enables them.
